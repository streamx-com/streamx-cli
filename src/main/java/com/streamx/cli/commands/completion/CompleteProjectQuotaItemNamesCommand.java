package com.streamx.cli.commands.completion;

import com.streamx.cli.framework.AbstractCommand;
import com.streamx.cli.framework.CommandResult;
import com.streamx.cli.platform.PlatformClients;
import com.streamx.cli.platform.PlatformContext;
import com.streamx.cli.platform.ProjectQuotaApi;
import com.streamx.cli.platform.generated.model.ProjectQuotaItem;
import java.util.List;
import picocli.CommandLine;

@CommandLine.Command(
    name = "__complete-quota-item-names",
    hidden = true,
    header = "Internal: list project quota item names for shell completion"
)
public class CompleteProjectQuotaItemNamesCommand extends AbstractCommand<List<String>> {
  @CommandLine.Parameters(index = "0", arity = "0..1", description = "Organization ID")
  public String orgId;

  @CommandLine.Parameters(index = "1", arity = "0..1", description = "Project ID")
  public String projectId;

  @Override
  public CommandResult<List<String>> runCommand() {
    String org = PlatformContext.completionOrg(orgId);
    String project = PlatformContext.completionProject(projectId);

    if (org == null || project == null) {
      return new CommandResult<>(List.of());
    }
    try (PlatformClients client = PlatformClients.completion()) {
      return new CommandResult<>(new ProjectQuotaApi(client).quotaItems(org,
              project).stream()
          .map(ProjectQuotaItem::getName)
          .toList());
    } catch (RuntimeException anyFailure) {
      return new CommandResult<>(List.of());
    }
  }

  @Override
  public String getTextOutput(CommandResult<List<String>> result) {
    return String.join("\n", result.getData());
  }
}
