package com.streamx.cli.commands.project.config;

import com.streamx.cli.commands.project.ProjectScopedOptions;
import com.streamx.cli.framework.AbstractCommand;
import com.streamx.cli.framework.CommandResult;
import com.streamx.cli.platform.PlatformClients;
import com.streamx.cli.platform.PlatformContext;
import com.streamx.cli.platform.ProjectConfigApi;
import picocli.CommandLine;

public abstract class ConfigRequestCommand<T> extends AbstractCommand<T> {

  @CommandLine.Mixin
  ProjectScopedOptions scope;

  @Override
  public CommandResult<T> runCommand() {
    PlatformContext.OrgProject context =
        PlatformContext.orgAndProject(scope.orgId, scope.projectId);
    try (PlatformClients clients = PlatformClients.fromConfig()) {
      return new CommandResult<>(request(new ProjectConfigApi(clients), context));
    }
  }

  protected abstract T request(ProjectConfigApi api, PlatformContext.OrgProject context);
}
