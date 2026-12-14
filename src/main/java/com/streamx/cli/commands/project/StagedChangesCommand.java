package com.streamx.cli.commands.project;

import com.fasterxml.jackson.databind.JsonNode;
import com.streamx.cli.commands.project.repo.ProjectScopedOptions;
import com.streamx.cli.framework.AbstractCommand;
import com.streamx.cli.framework.CommandResult;
import com.streamx.cli.platform.PlatformClients;
import com.streamx.cli.platform.PlatformContext;
import com.streamx.cli.platform.domains.generated.api.ProjectConfigChangesResourceApi;
import picocli.CommandLine;

@CommandLine.Command(name = "staged-changes", header = "Review all staged project changes")
public class StagedChangesCommand extends AbstractCommand<JsonNode> {

  @CommandLine.Mixin
  ProjectScopedOptions scope;

  @CommandLine.ArgGroup
  Action action;

  static class Action {
    @CommandLine.Option(names = "--apply", description = "Publish all staged project changes")
    boolean apply;

    @CommandLine.Option(names = "--discard", description = "Discard all staged project changes")
    boolean discard;
  }

  @Override
  public CommandResult<JsonNode> runCommand() {
    PlatformContext.OrgProject context =
        PlatformContext.orgAndProject(scope.orgId, scope.projectId);
    try (PlatformClients clients = PlatformClients.fromConfig()) {
      ProjectConfigChangesResourceApi api = clients.api(ProjectConfigChangesResourceApi.class);
      if (action == null) {
        return new CommandResult<>(clients.call(() -> api.listProjectConfigChanges(
            context.org(), context.project(), null, null),
            JsonNode.class));
      }
      if (action.apply) {
        clients.call(() -> api.applyProjectConfigChanges(context.org(), context.project(),
            null, null));
      } else {
        clients.call(() -> api.discardProjectConfigChanges(context.org(), context.project(),
            null, null));
      }
      return new CommandResult<>(null);
    }
  }

  @Override
  public String getTextOutput(CommandResult<JsonNode> result) {
    if (action != null) {
      return action.apply ? "Staged changes applied." : "Staged changes discarded.";
    }
    JsonNode diff = result.getData();
    if (!diff.path("present").asBoolean()) {
      return "No staged changes.";
    }
    return diff.path("differences").toPrettyString();
  }
}
