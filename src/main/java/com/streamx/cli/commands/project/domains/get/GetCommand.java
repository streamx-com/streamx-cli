package com.streamx.cli.commands.project.domains.get;

import static com.streamx.cli.i18n.MessageProvider.msg;

import com.streamx.cli.commands.project.ProjectScopedOptions;
import com.streamx.cli.commands.project.domains.DomainReadiness;
import com.streamx.cli.commands.project.domains.DomainWaitOptions;
import com.streamx.cli.commands.project.domains.DomainsSupport;
import com.streamx.cli.framework.AbstractCommand;
import com.streamx.cli.framework.CliException;
import com.streamx.cli.framework.CommandResult;
import com.streamx.cli.platform.DomainCompletionCandidates;
import com.streamx.cli.platform.DomainStatusView;
import com.streamx.cli.platform.DomainView;
import com.streamx.cli.platform.PlatformClients;
import com.streamx.cli.platform.PlatformContext;
import com.streamx.cli.platform.ProjectDomainView;
import com.streamx.cli.platform.ProjectDomainsApi;
import com.streamx.cli.platform.generated.model.DomainStatus.DnsChecksEnum;
import java.util.stream.Collectors;
import picocli.CommandLine;

@CommandLine.Command(
    name = "get",
    header = "Show DNS verification and TLS certificate status",
    description = {
        "Users with Editor and Owners roles can also see required DNS records "
            + "and TLS certificate readiness. "
            + "By default, the command succeeds even if the domain is not ready. "
            + "With --wait, the command exits with code 1 on timeout."
    },
    footer = {
        "",
        "Examples:",
        "  streamx project domains get shop.example.com",
        "  streamx project domains get shop --fail-if-not-ready",
        "  streamx project domains get shop.example.com --wait --wait-timeout 10m"
    }
)
public class GetCommand extends AbstractCommand<DomainView> {

  @CommandLine.Parameters(
      index = "0",
      paramLabel = "<domain>",
      completionCandidates = DomainCompletionCandidates.class,
      description = "Domain ID or domain name"
  )
  public String idOrDomain;

  @CommandLine.Mixin
  ProjectScopedOptions scope;

  @CommandLine.Mixin
  DomainWaitOptions options;

  @CommandLine.Option(
      names = "--fail-if-not-ready",
      description = "Exit with code 1 unless DNS checks pass and the TLS certificate is ready"
  )
  public boolean failIfNotReady;

  @Override
  public String getTextOutput(CommandResult<DomainView> result) {
    return DomainsSupport.formatDomain(result.getData());
  }

  @Override
  public CommandResult<DomainView> runCommand() {
    PlatformContext.OrgProject context =
        PlatformContext.orgAndProject(scope.orgId, scope.projectId);
    try (PlatformClients client = PlatformClients.fromConfig()) {
      ProjectDomainsApi api = new ProjectDomainsApi(client);
      ProjectDomainView configured = DomainsSupport.getByDomainName(
          api.list(context.org(), context.project()),
          DomainsSupport.normalizeDomain(idOrDomain), context.project());
      String domain = configured.domain();
      if (!api.canReadSetup(context.org(), context.project(), domain)) {
        if (options.wait || failIfNotReady) {
          throw new CliException(msg.domainSetupRequiresEditor());
        }
        return new CommandResult<>(DomainStatusView.fromSavedStatus(configured));
      }
      if (options.wait) {
        return new DomainReadiness(api, context, options.waitTimeout).awaitReady(configured);
      }
      DomainStatusView status = api.status(context.org(), context.project(), configured);
      CommandResult<DomainView> result = new CommandResult<>(status);
      if (Boolean.TRUE.equals(status.getReady())) {
        System.err.println(msg.domainTlsCertificateReady(domain));
      } else if (failIfNotReady) {
        result.setError(new CliException(nextStep(status)));
      }
      return result;
    }
  }

  private static String nextStep(DomainStatusView status) {
    String domain = status.domain();

    if (status.dnsChecks() == DnsChecksEnum.FAILED) {
      return msg.domainDnsChecksRetry(domain);
    }

    if (status.dnsChecks() != DnsChecksEnum.PASSED) {
      return msg.domainDnsChecksNotPassed(domain);
    }

    if (status.tlsCertificate() == null) {
      return msg.domainTlsCertificateCheckFailed(domain);
    }
    return switch (status.tlsCertificate()) {
      case DOMAIN_NOT_IN_MESH_ROUTES -> msg.domainNotInMeshRoutes(domain);
      case TLS_CERTIFICATE_NOT_READY -> msg.domainTlsCertificateNotReady(domain);
      case ACME_DELEGATION_RECORD_INVALID -> msg.domainAcmeDelegationRecordInvalid(domain);
      case TLS_CERTIFICATE_INVALID -> msg.domainTlsCertificateInvalid(domain);
      case TLS_CERTIFICATE_READY -> {
        String problems = status.records().stream()
            .filter(record -> !record.inPlace())
            .map(record -> msg.domainRecordProblem(DomainsSupport.recordTitle(record),
                record.name(), DomainsSupport.describeDnsRecord(record.status())))
            .collect(Collectors.joining(System.lineSeparator()));
        yield problems.isEmpty() ? msg.domainIncompleteDnsStatus(domain) : problems;
      }
      case DNS_CHECKS_NOT_PASSED, TLS_CERTIFICATE_CHECK_FAILED ->
          msg.domainTlsCertificateCheckFailed(domain);
    };
  }
}
