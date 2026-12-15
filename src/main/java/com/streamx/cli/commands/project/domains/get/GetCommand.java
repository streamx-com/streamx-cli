package com.streamx.cli.commands.project.domains.get;

import static com.streamx.cli.i18n.MessageProvider.msg;

import com.streamx.cli.commands.project.ProjectScopedOptions;
import com.streamx.cli.commands.project.domains.DomainsSupport;
import com.streamx.cli.commands.project.domains.DurationConverter;
import com.streamx.cli.framework.AbstractCommand;
import com.streamx.cli.framework.CliException;
import com.streamx.cli.framework.CommandResult;
import com.streamx.cli.framework.DetailsView;
import com.streamx.cli.framework.TextList;
import com.streamx.cli.platform.DnsRecordCheckView;
import com.streamx.cli.platform.DomainCompletionCandidates;
import com.streamx.cli.platform.DomainStatusView;
import com.streamx.cli.platform.PlatformClients;
import com.streamx.cli.platform.PlatformContext;
import com.streamx.cli.platform.ProjectDomainView;
import com.streamx.cli.platform.ProjectDomainsApi;
import com.streamx.cli.platform.generated.model.DomainStatus.DnsChecksEnum;
import com.streamx.cli.platform.generated.model.DomainStatusRecordsInner.StatusEnum;
import java.time.Duration;
import java.time.Instant;
import java.util.stream.Collectors;
import picocli.CommandLine;

@CommandLine.Command(
    name = "get",
    header = "Show DNS verification and TLS certificate status",
    description = {
        "Editors and owners can also see required DNS records and TLS certificate readiness. "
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
public class GetCommand extends AbstractCommand<DomainStatusView> {

  @CommandLine.Parameters(
      index = "0",
      paramLabel = "<domain>",
      completionCandidates = DomainCompletionCandidates.class,
      description = "Domain ID or domain name"
  )
  public String idOrDomain;

  @CommandLine.Mixin
  ProjectScopedOptions scope;

  @CommandLine.Option(
      names = "--wait",
      description = "Check every 5 seconds until DNS checks pass and the TLS certificate is ready"
  )
  public boolean wait;

  @CommandLine.Option(
      names = "--wait-timeout",
      paramLabel = "<duration>",
      defaultValue = "1h",
      converter = DurationConverter.class,
      description = "Maximum wait with --wait, such as 10m or 1h"
  )
  public Duration waitTimeout;

  @CommandLine.Option(
      names = "--fail-if-not-ready",
      description = "Exit with code 1 unless DNS checks pass and the TLS certificate is ready"
  )
  public boolean failIfNotReady;

  @Override
  public String getTextOutput(CommandResult<DomainStatusView> result) {
    DomainStatusView status = result.getData();
    DetailsView summary = new DetailsView()
        .row("Domain ID", status.id())
        .row("Domain name", status.domain())
        .row("DNS checks", DomainsSupport.describeDnsChecks(status.dnsChecks()))
        .row("Details", DomainsSupport.describeDnsCheckReason(status.failureReason()))
        .row("Attempts", status.attempts() == null ? null : status.attempts().toString())
        .row("Last checked", status.lastCheckedAt())
        .row("Next check", status.nextCheckAt())
        .row("Verified at", status.verifiedAt());
    if (status.tlsCertificate() != null) {
      summary.row("TLS certificate", DomainsSupport.describeTlsCertificate(status.tlsCertificate()))
          .row("Live check at", status.checkedAt());
    }
    TextList records = new TextList();
    for (DnsRecordCheckView record : status.records()) {
      DetailsView details = new DetailsView()
          .row("Status", DomainsSupport.describeDnsRecord(record.status()))
          .row("Record type", record.type() == null ? null : record.type().toString())
          .row("Name", record.name())
          .row("Expected value", formatExpected(record));
      if (record.status() == StatusEnum.DNS_RECORD_VALUE_MISMATCH
          && !record.found().isEmpty()) {
        details.row("Found value", String.join(", ", record.found()));
      }
      records.item(recordTitle(record), details);
    }
    String recordList = records.render();
    return recordList.isEmpty() ? summary.render()
        : summary.render() + System.lineSeparator().repeat(2) + recordList;
  }

  @Override
  public CommandResult<DomainStatusView> runCommand() {
    PlatformContext.OrgProject context =
        PlatformContext.orgAndProject(scope.orgId, scope.projectId);
    try (PlatformClients client = PlatformClients.fromConfig()) {
      ProjectDomainsApi api = new ProjectDomainsApi(client);
      ProjectDomainView configured = DomainsSupport.requireDomain(
          api.list(context.org(), context.project()),
          DomainsSupport.normalizeDomain(idOrDomain), context.project());
      String domain = configured.domain();
      if (!api.canReadSetup(context.org(), context.project(), domain)) {
        if (wait || failIfNotReady) {
          throw new CliException(msg.domainSetupRequiresEditor());
        }
        return new CommandResult<>(DomainStatusView.fromSavedStatus(configured));
      }
      Instant deadline = Instant.now().plus(waitTimeout);
      Duration interval = DomainsSupport.resolvePollInterval();

      while (true) {
        DomainStatusView status = api.status(context.org(), context.project(), configured);
        CommandResult<DomainStatusView> result = new CommandResult<>(status);

        if (Boolean.TRUE.equals(status.getReady())) {
          System.err.println(msg.domainTlsCertificateReady(domain));
          return result;
        }
        if (!wait) {
          if (failIfNotReady) {
            result.setError(new CliException(nextStep(status)));
          }
          return result;
        }

        // Earlier rounds are progress: stdout keeps a single result, also for -o json or yaml.
        System.err.println(getTextOutput(result));
        System.err.println();

        if (!DomainsSupport.waitForNextPoll(interval, deadline)) {
          result.setError(new CliException(
              msg.domainVerificationWaitTimedOut(domain, DurationConverter.format(waitTimeout))));
          return result;
        }
        configured = DomainsSupport.requireDomain(
            api.list(context.org(), context.project()), domain, context.project());
      }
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
      case TLS_CERTIFICATE_READY -> status.records().stream()
          .filter(record -> !record.inPlace())
          .map(record -> msg.domainRecordProblem(recordTitle(record), record.name(),
              DomainsSupport.describeDnsRecord(record.status())))
          .collect(Collectors.joining(System.lineSeparator()));
      case DNS_CHECKS_NOT_PASSED, TLS_CERTIFICATE_CHECK_FAILED ->
          msg.domainTlsCertificateCheckFailed(domain);
    };
  }

  private static String recordTitle(DnsRecordCheckView record) {
    if (record.purpose() == null) {
      return msg.domainRecordTitle();
    }
    return switch (record.purpose()) {
      case OWNERSHIP_VERIFICATION -> msg.domainOwnershipRecordTitle();
      case ACME_DELEGATION -> msg.domainAcmeRecordTitle();
    };
  }

  private static String formatExpected(DnsRecordCheckView record) {
    return record.expected().isEmpty() ? "-" : String.join(" or ", record.expected());
  }

}
