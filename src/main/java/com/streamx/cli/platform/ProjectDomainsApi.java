package com.streamx.cli.platform;

import static com.streamx.cli.i18n.MessageProvider.msg;

import com.streamx.cli.framework.CliException;
import com.streamx.cli.platform.generated.api.DomainsApi;
import com.streamx.cli.platform.generated.model.CloudConfigDiffResponse;
import com.streamx.cli.platform.generated.model.DomainRequest;
import com.streamx.cli.platform.generated.model.DomainStatus;
import com.streamx.cli.platform.generated.model.ProjectDomainDnsRecords;
import com.streamx.cli.platform.generated.model.ProjectDomains;
import com.streamx.cli.platform.generated.model.VerifyDomain200Response;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

public class ProjectDomainsApi {

  private static final int BAD_REQUEST = 400;
  private static final int FORBIDDEN = 403;
  private static final int NOT_IMPLEMENTED = 501;
  // Field errors name the entry of the request body by its ID, alone or inside a longer path,
  // such as domains[shop] or domains<K>[shop].
  private static final Pattern DOMAIN_ID = Pattern.compile("domains(<K>)?\\[([^\\]]+)]");

  private final PlatformClients clients;
  private final DomainsApi api;

  public ProjectDomainsApi(PlatformClients clients) {
    this.clients = clients;
    this.api = clients.api(DomainsApi.class);
  }

  public List<ProjectDomainView> list(String orgId, String projectId) {
    return views(call(projectId, () -> clients.call(
        () -> api.getProjectDomains(orgId, projectId, null, null), ProjectDomains.class)));
  }

  public ProjectDomainDnsRecords dnsRecords(String orgId, String projectId, String domain) {
    try {
      return clients.call(
          () -> api.getProjectDomainDnsRecords(domain, orgId, projectId, null, null),
          ProjectDomainDnsRecords.class);
    } catch (PlatformClients.NotFoundException e) {
      // A domain may have been removed since listing it. Denied access also returns 404.
      if (!canReadSetup(orgId, projectId, domain)) {
        throw new CliException(msg.domainSetupRequiresEditor(), e);
      }
      throw new CliException(msg.domainNotConfigured(domain, projectId), e);
    } catch (PlatformClients.RequestFailedException e) {
      if (e.status() == FORBIDDEN) {
        throw new CliException(msg.domainSetupRequiresEditor(), e);
      }
      throw translateFailure(e);
    }
  }

  public Map<String, String> staged(String orgId, String projectId) {
    CloudConfigDiffResponse diff = call(projectId,
        () -> new ProjectConfigApi(clients).changes(orgId, projectId, "/domains"));
    Map<String, String> domains = diff.getStaged().getDomains();
    return domains == null ? Map.of() : domains;
  }

  public void remove(String orgId, String projectId, String id) {
    edit(orgId, projectId, Map.of(), () -> {
      clients.call(() -> api.removeProjectDomain(id, orgId, projectId, null, null));
      return null;
    });
  }

  public ProjectDomainDnsRecords add(String orgId, String projectId, String id, String domain) {
    DomainRequest body = new DomainRequest().id(id).domain(domain);
    return edit(orgId, projectId, Map.of(id, domain), () -> clients.call(
        () -> api.addProjectDomain(orgId, projectId, body, null, null),
        ProjectDomainDnsRecords.class));
  }

  private <T> T edit(String orgId, String projectId, Map<String, String> domains,
      Supplier<T> request) {
    try {
      return request.get();
    } catch (PlatformClients.NotFoundException e) {
      // Edits can return 404 for denied access. Only name the required role for a visible project.
      list(orgId, projectId);
      if (!canEdit(orgId, projectId)) {
        throw new CliException(msg.domainEditDenied(projectId), e);
      }
      throw e;
    } catch (PlatformClients.RequestFailedException e) {
      if (e.status() == FORBIDDEN) {
        throw new CliException(msg.domainEditDenied(projectId), e);
      }
      if (e.status() == BAD_REQUEST && !e.violations().isEmpty()) {
        throw new CliException(msg.couldNotAddDomain(rejected(e.violations(), domains)), e);
      }
      throw translateFailure(e);
    }
  }

  public ProjectDomainView verifyDomain(String orgId, String projectId, String domain) {
    try {
      return ProjectDomainView.from(clients.call(
          () -> api.verifyDomain(domain, orgId, projectId, null, null),
          VerifyDomain200Response.class));
    } catch (PlatformClients.NotFoundException e) {
      if (!permitted(() -> clients.call(
          () -> api.verifyDomain(domain, orgId, projectId, true, null)))) {
        throw new CliException(msg.domainVerificationDenied(projectId), e);
      }
      throw new CliException(msg.domainNotConfigured(domain, projectId), e);
    } catch (PlatformClients.RequestFailedException e) {
      if (e.status() == FORBIDDEN) {
        throw new CliException(msg.domainVerificationDenied(projectId), e);
      }
      throw translateFailure(e);
    }
  }

  private boolean canEdit(String orgId, String projectId) {
    return permitted(() -> clients.call(
        () -> api.addProjectDomain(orgId, projectId, null, true, null)));
  }

  public boolean canReadSetup(String orgId, String projectId, String domain) {
    return permitted(() -> clients.call(
        () -> api.getProjectDomainStatus(domain, orgId, projectId, true, null)));
  }

  private static boolean permitted(Runnable check) {
    try {
      check.run();
      return true;
    } catch (PlatformClients.NotFoundException e) {
      return false;
    } catch (PlatformClients.RequestFailedException e) {
      if (e.status() == FORBIDDEN) {
        return false;
      }
      throw translateFailure(e);
    }
  }

  /**
   * Checks the required DNS records and the TLS certificate served by the project's
   * StreamX endpoints.
   */
  public DomainStatusView status(String orgId, String projectId, ProjectDomainView domain) {
    return DomainStatusView.from(domain, call(projectId, () -> clients.call(
        () -> api.getProjectDomainStatus(domain.domain(), orgId, projectId, null, null),
        DomainStatus.class)));
  }

  private static <T> T call(String projectId, Supplier<T> request) {
    try {
      return request.get();
    } catch (PlatformClients.NotFoundException e) {
      throw new CliException(msg.domainsNotFound(projectId), e);
    } catch (PlatformClients.RequestFailedException e) {
      throw translateFailure(e);
    }
  }

  private static CliException translateFailure(PlatformClients.RequestFailedException e) {
    return e.status() == NOT_IMPLEMENTED ? new CliException(msg.domainsNotSupported(), e) : e;
  }

  private static List<ProjectDomainView> views(ProjectDomains domains) {
    if (domains == null || domains.getDomains() == null) {
      return List.of();
    }
    return domains.getDomains().stream().map(ProjectDomainView::from).toList();
  }

  static String rejected(List<PlatformClients.Violation> violations,
      Map<String, String> domains) {
    return violations.stream()
        .map(violation -> "  " + validationError(violation, domains))
        .collect(Collectors.joining(System.lineSeparator()));
  }

  private static String validationError(PlatformClients.Violation violation,
      Map<String, String> domains) {
    Matcher id = DOMAIN_ID.matcher(violation.field());
    if (!id.find()) {
      return msg.domainsValidationError(violation.message());
    }
    String domainId = id.group(2);
    if (id.group(1) != null || violation.field().endsWith(".<map key>")) {
      return msg.domainIdValidationError(domainId, violation.message());
    }
    String domainName = domains.get(domainId);
    return domainName == null || domainName.isBlank()
        ? msg.domainByIdValidationError(domainId, violation.message())
        : msg.domainNameValidationError(domainName, violation.message());
  }
}
