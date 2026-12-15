package com.streamx.cli.commands.project.quota.list;

import static com.streamx.cli.i18n.MessageProvider.msg;

import com.streamx.cli.framework.AbstractCommand;
import com.streamx.cli.framework.CliException;
import com.streamx.cli.framework.CommandResult;
import com.streamx.cli.framework.TextTable;
import com.streamx.cli.platform.OrgIdCompletionCandidates;
import com.streamx.cli.platform.PlatformClients;
import com.streamx.cli.platform.PlatformContext;
import com.streamx.cli.platform.ProjectIdCompletionCandidates;
import com.streamx.cli.platform.ProjectQuotaApi;
import com.streamx.cli.platform.generated.model.ProjectQuotaItem;
import java.util.Arrays;
import java.util.List;
import picocli.CommandLine;

@CommandLine.Command(
    name = "list",
    header = "Show quota usage and limits for a project"
)
public class ListCommand extends AbstractCommand<List<ProjectQuotaItem>> {
  @CommandLine.Option(
      names = "--org",
      paramLabel = "<orgId>",
      description = "Organization ID (defaults to the current organization)",
      completionCandidates = OrgIdCompletionCandidates.class
  )
  public String orgId;

  @CommandLine.Parameters(
      index = "0",
      arity = "0..1",
      description = "Project ID (defaults to the current project)",
      completionCandidates = ProjectIdCompletionCandidates.class
  )
  public String projectId;

  @CommandLine.Option(
      names = "--usage-threshold",
      description = "Show only quotas at or above given threshold, Takes values from 0.0 to 1.0"
  )
  public Double usageThreshold;

  @Override
  public String getTextOutput(CommandResult<List<ProjectQuotaItem>> result) {
    List<ProjectQuotaItem> quotaItems = result.getData();

    if (quotaItems.isEmpty()) {
      return usageThreshold != null ? msg.projectQuotaNoItemsWithinThreshold()
          : msg.projectQuotaItemsListEmpty();
    }

    return TextTable.render(
        List.of("NAME", "USED", "MAX", "STATUS"),
        quotaItems.stream()
            .map(cluster -> Arrays.asList(
                cluster.getName(),
                cluster.getUsed(),
                cluster.getMax(),
                Integer.parseInt(cluster.getUsed()) >= Integer.parseInt(cluster.getMax())
                    ? "Limit reached" : "Within limit"))
            .toList());
  }

  @Override
  public CommandResult<List<ProjectQuotaItem>> runCommand() {
    PlatformContext.OrgProject context = PlatformContext.orgAndProject(orgId, projectId);
    orgId = context.org();
    projectId = context.project();
    try (PlatformClients client = PlatformClients.fromConfig()) {
      if (usageThreshold != null) {
        if (usageThreshold < 0 || usageThreshold > 1) {
          throw new CliException(msg.projectQuotaThresholdMustBeFrom0To1());
        }

        return new CommandResult<>(new ProjectQuotaApi(client)
            .quotaItemsWithThreshold(orgId, projectId, usageThreshold));
      }

      return new CommandResult<>(new ProjectQuotaApi(client).quotaItems(orgId, projectId));
    }
  }
}
