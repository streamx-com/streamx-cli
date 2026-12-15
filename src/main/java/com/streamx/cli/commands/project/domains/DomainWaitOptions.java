package com.streamx.cli.commands.project.domains;

import static com.streamx.cli.i18n.MessageProvider.msg;

import com.streamx.cli.framework.CliException;
import com.streamx.cli.framework.CommandResult;
import com.streamx.cli.platform.DomainStatusView;
import com.streamx.cli.platform.PlatformContext;
import com.streamx.cli.platform.ProjectDomainView;
import com.streamx.cli.platform.ProjectDomainsApi;
import java.time.Duration;
import java.time.Instant;
import java.util.function.BiFunction;
import picocli.CommandLine;

public class DomainWaitOptions {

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
  private Duration waitTimeout;

  public Instant deadline() {
    return Instant.now().plus(waitTimeout);
  }

  public String timeoutMessage(String domain) {
    return msg.domainVerificationWaitTimedOut(domain, DurationConverter.format(waitTimeout));
  }
  
  public <T> CommandResult<T> awaitReady(ProjectDomainsApi api, PlatformContext.OrgProject context,
      ProjectDomainView configured, Instant deadline,
      BiFunction<ProjectDomainView, DomainStatusView, T> output) {
    Duration interval = DomainsSupport.resolvePollInterval();
    String domain = configured.domain();
    while (true) {
      DomainStatusView status = api.status(context.org(), context.project(), configured);
      if (Boolean.TRUE.equals(status.getReady())) {
        System.err.println(msg.domainTlsCertificateReady(domain));
        return new CommandResult<>(output.apply(configured, status));
      }

      // Keep stdout for the final result, including for JSON and YAML.
      System.err.println(DomainsSupport.formatStatus(status, false));
      System.err.println();
      if (!DomainsSupport.waitForNextPoll(interval, deadline)) {
        CommandResult<T> result = new CommandResult<>(output.apply(configured, status));
        result.setError(new CliException(timeoutMessage(domain)));
        return result;
      }
      configured = DomainsSupport.findDomain(api.list(context.org(), context.project()), domain)
          .orElseThrow(() -> new CliException(
              msg.domainRemovedWhileWaiting(domain, context.project())));
    }
  }
}
