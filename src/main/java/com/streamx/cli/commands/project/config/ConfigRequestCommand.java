package com.streamx.cli.commands.project.config;

import com.fasterxml.jackson.databind.JsonNode;
import com.streamx.cli.commands.project.ProjectScopedOptions;
import com.streamx.cli.framework.AbstractCommand;
import com.streamx.cli.framework.CommandResult;
import com.streamx.cli.platform.PlatformClients;
import com.streamx.cli.platform.PlatformContext;
import com.streamx.cli.platform.ProjectConfigApi;
import picocli.CommandLine;

public abstract class ConfigRequestCommand extends AbstractCommand<JsonNode> {

  @CommandLine.Mixin
  ProjectScopedOptions scope;

  @Override
  public CommandResult<JsonNode> runCommand() {
    PlatformContext.OrgProject context =
        PlatformContext.orgAndProject(scope.orgId, scope.projectId);
    try (PlatformClients clients = PlatformClients.fromConfig()) {
      return new CommandResult<>(request(new ProjectConfigApi(clients), context));
    }
  }

  protected abstract JsonNode request(ProjectConfigApi api, PlatformContext.OrgProject context);
}
