package com.streamx.cli.commands.project.domains;

import static com.streamx.cli.i18n.MessageProvider.msg;

import com.streamx.cli.framework.CliException;
import com.streamx.cli.framework.CommandResult;
import com.streamx.cli.platform.DomainStatusView;
import com.streamx.cli.platform.DomainView;
import com.streamx.cli.platform.PlatformContext;
import com.streamx.cli.platform.ProjectDomainView;
import com.streamx.cli.platform.ProjectDomainsApi;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;

public final class DomainReadiness {

  private final ProjectDomainsApi api;
  private final PlatformContext.OrgProject context;
  private final Duration timeout;
  private final Instant deadline;
  private final Duration interval = DomainsSupport.resolvePollInterval();

  public DomainReadiness(ProjectDomainsApi api, PlatformContext.OrgProject context,
      Duration timeout) {
    this.api = api;
    this.context = context;
    this.timeout = timeout;
    this.deadline = Instant.now().plus(timeout);
  }

  public CommandResult<DomainView> awaitVerification(ProjectDomainView before) {
    String domain = before.domain();
    System.err.println(msg.domainDnsCheckWaiting(domain));
    boolean restarted = false;
    String reported = null;
    while (true) {
      ProjectDomainView current = refresh(domain);
      boolean newCheck = !Objects.equals(current.lastCheckedAt(), before.lastCheckedAt());
      if (newCheck && current.dnsChecksPassed()) {
        System.err.println(msg.domainDnsChecksPassed(domain));
        return awaitReady(current);
      }
      // A scheduled check may have failed between the initial read and the verification
      // request. Ignore that failure until we see the new verification window start.
      restarted = restarted || newCheck && !current.failed();
      DomainStatusView status = status(current);
      if (restarted && current.failed()) {
        return failure(status, msg.domainDnsChecksFailed(
            domain, DomainsSupport.describeDnsCheckReason(current.failureReason())));
      }
      if (restarted) {
        String progress = getProgress(current);
        if (!progress.equals(reported)) {
          System.err.println(progress);
          reported = progress;
        }
      }
      if (!DomainsSupport.waitForNextPoll(interval, deadline)) {
        return timedOut(status);
      }
    }
  }

  public CommandResult<DomainView> awaitReady(ProjectDomainView configured) {
    String domain = configured.domain();
    while (true) {
      DomainStatusView status = status(configured);
      if (Boolean.TRUE.equals(status.getReady())) {
        System.err.println(msg.domainTlsCertificateReady(domain));
        return new CommandResult<>(status);
      }
      System.err.println(DomainsSupport.formatStatus(status, false));
      System.err.println();
      if (!DomainsSupport.waitForNextPoll(interval, deadline)) {
        return timedOut(status);
      }
      configured = refresh(domain);
    }
  }

  private DomainStatusView status(ProjectDomainView configured) {
    return api.status(context.org(), context.project(), configured);
  }

  private ProjectDomainView refresh(String domain) {
    return DomainsSupport.findDomain(api.list(context.org(), context.project()), domain)
        .orElseThrow(() -> new CliException(
            msg.domainRemovedWhileWaiting(domain, context.project())));
  }

  private CommandResult<DomainView> timedOut(DomainStatusView status) {
    return failure(status, msg.domainVerificationWaitTimedOut(
        status.domain(), DurationConverter.format(timeout)));
  }

  private static CommandResult<DomainView> failure(DomainStatusView status, String message) {
    CommandResult<DomainView> result = new CommandResult<>(status);
    result.setError(new CliException(message));
    return result;
  }

  private static String getProgress(ProjectDomainView domain) {
    String reason = DomainsSupport.describeDnsCheckReason(domain.failureReason());
    String nextCheck = DomainsSupport.formatTimestamp(domain.nextCheckAt());
    if (reason == null) {
      return nextCheck == null
          ? msg.domainCheckingDns(domain.domain())
          : msg.domainCheckingDnsUntil(domain.domain(), nextCheck);
    }
    return nextCheck == null
        ? msg.domainDnsChecksPending(reason)
        : msg.domainDnsChecksPendingUntil(reason, nextCheck);
  }
}
