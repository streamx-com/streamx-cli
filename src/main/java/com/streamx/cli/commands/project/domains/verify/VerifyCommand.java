package com.streamx.cli.commands.project.domains.verify;

import static com.streamx.cli.i18n.MessageProvider.msg;

import com.streamx.cli.commands.project.ProjectScopedOptions;
import com.streamx.cli.commands.project.domains.DomainReadiness;
import com.streamx.cli.commands.project.domains.DomainWaitOptions;
import com.streamx.cli.commands.project.domains.DomainsSupport;
import com.streamx.cli.framework.AbstractCommand;
import com.streamx.cli.framework.CliException;
import com.streamx.cli.framework.CommandResult;
import com.streamx.cli.platform.DomainCompletionCandidates;
import com.streamx.cli.platform.DomainView;
import com.streamx.cli.platform.PlatformClients;
import com.streamx.cli.platform.PlatformContext;
import com.streamx.cli.platform.ProjectDomainView;
import com.streamx.cli.platform.ProjectDomainsApi;
import picocli.CommandLine;

@CommandLine.Command(
    name = "verify",
    header = "Request domain verification",
    description = {
        "Restart pending or failed DNS checks. Checks that already passed are not restarted. "
            + "With --wait, exits with code 1 if the DNS checks fail or waiting times out."
    },
    footer = {
        "",
        "Examples:",
        "  streamx project domains verify shop",
        "  streamx project domains verify shop.example.com --wait --wait-timeout 10m"
    }
)
public class VerifyCommand extends AbstractCommand<DomainView> {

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
      ProjectDomainView before = DomainsSupport.getByDomainName(
          api.list(context.org(), context.project()),
          DomainsSupport.normalizeDomain(idOrDomain),
          context.project());
      String domain = before.domain();
      if (options.wait && !api.canReadSetup(context.org(), context.project(), domain)) {
        throw new CliException(msg.domainSetupRequiresEditor());
      }
      // The existing background lifecycle does not restart checks that have already passed.
      if (before.dnsChecksPassed()) {
        System.err.println(msg.domainDnsChecksAlreadyPassed(domain));
        return options.wait
            ? new DomainReadiness(api, context, options.waitTimeout).awaitReady(before)
            : new CommandResult<>(before);
      }
      ProjectDomainView requested = api.verifyDomain(context.org(), context.project(), domain);
      System.err.println(msg.domainVerificationRequested(domain));
      if (!options.wait) {
        System.err.println(msg.domainVerificationNextStep(domain));
        return new CommandResult<>(requested);
      }
      return new DomainReadiness(api, context, options.waitTimeout).awaitVerification(before);
    }
  }
}
