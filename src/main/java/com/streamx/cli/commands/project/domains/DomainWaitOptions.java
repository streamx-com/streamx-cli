package com.streamx.cli.commands.project.domains;

import java.time.Duration;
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
  public Duration waitTimeout;
}
