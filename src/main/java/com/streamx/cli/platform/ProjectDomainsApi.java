package com.streamx.cli.platform;

import static com.streamx.cli.i18n.MessageProvider.msg;

import com.streamx.cli.framework.CliException;
import com.streamx.cli.platform.domains.generated.api.DomainsApi;
import com.streamx.cli.platform.domains.generated.api.ProjectConfigChangesResourceApi;
import com.streamx.cli.platform.domains.generated.model.CloudConfigDiffPathRequest;
import com.streamx.cli.platform.domains.generated.model.CloudConfigDiffResponse;
import com.streamx.cli.platform.domains.generated.model.DomainRequest;
import com.streamx.cli.platform.domains.generated.model.DomainStatus;
import com.streamx.cli.platform.domains.generated.model.ProjectDomainDnsRecords;
import com.streamx.cli.platform.domains.generated.model.ProjectDomains;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class ProjectDomainsApi {

  private static final int BAD_REQUEST = 400;
  private static final int FORBIDDEN = 403;
  private static final int NOT_IMPLEMENTED = 501;
  // Field errors name the entry of the request body by its ID, alone or inside a longer path,
  // such as updateProjectDomains.domainsRequest.domains[shop].<map value>.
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
      if (e.status() == NOT_IMPLEMENTED) {
        throw new CliException(msg.domainsNotSupported(), e);
      }
      throw e;
    }
  }

  public Map<String, String> staged(String orgId, String projectId) {
    ProjectConfigChangesResourceApi changes = clients.api(ProjectConfigChangesResourceApi.class);
    CloudConfigDiffPathRequest filter = new CloudConfigDiffPathRequest().path("/domains");
    CloudConfigDiffResponse diff = call(projectId, () -> clients.call(
        () -> changes.filterProjectConfigChanges(orgId, projectId, filter, null, null),
        CloudConfigDiffResponse.class));
    Map<String, String> domains = diff.getStaged().getDomains();
    return domains == null ? Map.of() : domains;
  }

  public void remove(String orgId, String projectId, String id) {
    clients.call(() -> api.removeProjectDomain(id, orgId, projectId, null, null));
  }

  public ProjectDomainView add(String orgId, String projectId, String id, String domain) {
    DomainRequest body = new DomainRequest().domain(domain);
    try {
      return ProjectDomainView.fromAdded(call(projectId, () -> clients.call(
          () -> api.addProjectDomain(id, orgId, projectId, body, null, null),
          ProjectDomainDnsRecords.class)));
    } catch (PlatformClients.RequestFailedException e) {
      if (e.status() == BAD_REQUEST && !e.violations().isEmpty()) {
        throw new CliException(msg.domainsRejected(
            rejected(e.violations(), Map.of(id, domain))), e);
      }
      throw e;
    }
  }

  public void checkDomainDns(String orgId, String projectId, String domain) {
    call(projectId, () -> {
      clients.call(() -> api.checkDomainDns(domain, orgId, projectId, null, null));
      return null;
    });
  }

  public boolean canReadSetup(String orgId, String projectId, String domain) {
    try {
      clients.call(() -> api.getProjectDomainStatus(domain, orgId, projectId, true, null));
      return true;
    } catch (PlatformClients.NotFoundException e) {
      return false;
    } catch (PlatformClients.RequestFailedException e) {
      if (e.status() == FORBIDDEN) {
        return false;
      }
      if (e.status() == NOT_IMPLEMENTED) {
        throw new CliException(msg.domainsNotSupported(), e);
      }
      throw e;
    }
  }

  /**
   * Checks the required DNS records and the TLS certificate served by the project's
   * StreamX endpoints.
   */
  public DomainStatusView status(String orgId, String projectId, ProjectDomainView domain) {
    return DomainStatusView.from(domain.id(), call(projectId, () -> clients.call(
        () -> api.getProjectDomainStatus(domain.domain(), orgId, projectId, null, null),
        DomainStatus.class)));
  }

  private static <T> T call(String projectId, Supplier<T> request) {
    try {
      return request.get();
    } catch (PlatformClients.NotFoundException e) {
      throw new CliException(msg.domainsNotFound(projectId), e);
    } catch (PlatformClients.RequestFailedException e) {
      if (e.status() == NOT_IMPLEMENTED) {
        throw new CliException(msg.domainsNotSupported(), e);
      }
      throw e;
    }
  }

  private static List<ProjectDomainView> views(ProjectDomains domains) {
    if (domains == null || domains.getDomains() == null) {
      return List.of();
    }
    return domains.getDomains().stream().map(ProjectDomainView::from).toList();
  }

  static String rejected(List<PlatformClients.Violation> violations,
      Map<String, String> domains) {
    List<String> lines = new ArrayList<>();
    for (PlatformClients.Violation violation : violations) {
      Matcher id = DOMAIN_ID.matcher(violation.field());
      String subject = "Domains";
      if (id.find()) {
        String domainId = id.group(2);
        String domainName = domains.get(domainId);
        if (id.group(1) != null || violation.field().endsWith(".<map key>")) {
          subject = "Domain ID '" + domainId + "'";
        } else if (domainName == null || domainName.isBlank()) {
          subject = "Domain with ID '" + domainId + "'";
        } else {
          subject = "Domain '" + domainName + "'";
        }
      }
      lines.add("  " + subject + ": " + violation.message());
    }
    return String.join(System.lineSeparator(), lines);
  }
}
