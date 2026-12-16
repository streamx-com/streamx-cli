package com.streamx.cli.commands.project.quota.requestincrease;

import static com.streamx.cli.i18n.MessageProvider.msg;

import com.streamx.cli.commands.project.ProjectScopedOptions;
import com.streamx.cli.framework.AbstractSilentCommand;
import com.streamx.cli.framework.CliException;
import com.streamx.cli.framework.CommandResult;
import com.streamx.cli.platform.PlatformClients;
import com.streamx.cli.platform.PlatformContext;
import com.streamx.cli.platform.ProjectQuotaApi;
import com.streamx.cli.platform.ProjectQuotaItemNameCompletionCandidates;
import com.streamx.cli.platform.generated.model.ProjectQuotaItem;
import picocli.CommandLine;

@CommandLine.Command(
    name = "request-increase",
    header = "Submit a request for a higher project quota limit"
)
public class RequestIncreaseCommand extends AbstractSilentCommand {
  @CommandLine.Mixin
  ProjectScopedOptions scope;

  @CommandLine.Parameters(
      index = "0",
      description = "Name of the quota to increase",
      completionCandidates = ProjectQuotaItemNameCompletionCandidates.class
  )
  public String quotaName;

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
    PlatformContext.OrgProject context = PlatformContext
        .orgAndProject(scope.orgId, scope.projectId);

    try (PlatformClients client = PlatformClients.fromConfig()) {
      ProjectQuotaApi api = new ProjectQuotaApi(client);

      ProjectQuotaItem quotaItem = api.quotaItem(context.org(), context.project(), quotaName);
      if (quotaItem == null) {
        throw new CliException(msg.projectQuotaItemNotFound());
      }

      if (Integer.parseInt(quotaItem.getMax()) >= newQuotaLimit) {
        throw new CliException(msg.projectQuotaNewLimitMustBeHigher());
      }

      api.requestQuotaIncrease(context.org(), context.project(),
          quotaName, newQuotaLimit, increaseBusinessJustification);

      System.err.println(msg.projectQuotaIncreaseRequestSubmitted());
      return new CommandResult<>(null);
    }
  }
}
