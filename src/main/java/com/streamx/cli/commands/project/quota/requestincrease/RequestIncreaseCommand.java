package com.streamx.cli.commands.project.quota.requestincrease;

import static com.streamx.cli.i18n.MessageProvider.msg;

import com.streamx.cli.framework.AbstractSilentCommand;
import com.streamx.cli.framework.CommandResult;
import com.streamx.cli.platform.OrgIdCompletionCandidates;
import com.streamx.cli.platform.PlatformClients;
import com.streamx.cli.platform.PlatformContext;
import com.streamx.cli.platform.ProjectIdCompletionCandidates;
import com.streamx.cli.platform.ProjectQuotaApi;
import com.streamx.cli.platform.ProjectQuotaItemNameCompletionCandidates;
import com.streamx.cli.platform.generated.model.ProjectQuotaItem;
import picocli.CommandLine;

@CommandLine.Command(
    name = "request-increase",
    header = "Submit a request for a higher project quota limit"
)
public class RequestIncreaseCommand extends AbstractSilentCommand {
  @CommandLine.Option(
      names = "--org",
      paramLabel = "<orgId>",
      description = "Organization ID (defaults to the current organization)",
      completionCandidates = OrgIdCompletionCandidates.class
  )
  public String orgId;

  @CommandLine.Option(
      names = "--project",
      paramLabel = "<projectId>",
      description = "Project ID (defaults to the current project)",
      completionCandidates = ProjectIdCompletionCandidates.class
  )
  public String projectId;

  @CommandLine.Parameters(
      index = "0",
      description = "Name of the quota item to increase",
      completionCandidates = ProjectQuotaItemNameCompletionCandidates.class
  )
  public String quotaItemName;

  @CommandLine.Option(
      names = "--limit",
      paramLabel = "<limit>",
      required = true,
      description = "Requested new quota limit (must be greater than the current limit)"
  )
  public Integer newQuotaLimit;

  @CommandLine.Option(
      names = "--justification",
      paramLabel = "<justification>",
      required = true,
      description = "Explain why the project needs a higher limit"
  )
  public String increaseBusinessJustification;

  @Override
  public CommandResult<Void> runCommand() {
    PlatformContext.OrgProject context = PlatformContext.orgAndProject(orgId, projectId);
    orgId = context.org();
    projectId = context.project();

    try (PlatformClients client = PlatformClients.fromConfig()) {
      ProjectQuotaApi api = new ProjectQuotaApi(client);

      ProjectQuotaItem quotaItem = api.quotaItem(orgId, projectId, quotaItemName);
      if (quotaItem == null) {
        System.err.println(msg.projectQuotaItemNotFound());
        return new CommandResult<>(null);
      }

      if (Integer.parseInt(quotaItem.getMax()) >= newQuotaLimit) {
        System.err.println(msg.projectQuotaNewLimitMustBeHigher());
        return new CommandResult<>(null);
      }

      api.requestQuotaIncrease(orgId, projectId,
          quotaItemName, newQuotaLimit, increaseBusinessJustification);

      System.err.println(msg.projectQuotaIncreaseRequestSubmitted());
      return new CommandResult<>(null);
    }
  }
}
