package com.streamx.cli.commands.project.repo.commits;

import static com.streamx.cli.i18n.MessageProvider.msg;

import com.streamx.cli.commands.project.ProjectScopedOptions;
import com.streamx.cli.converters.DurationConverter;
import com.streamx.cli.framework.AbstractCommand;
import com.streamx.cli.framework.CommandResult;
import com.streamx.cli.framework.TextTable;
import com.streamx.cli.platform.PlatformClients;
import com.streamx.cli.platform.PlatformContext;
import com.streamx.cli.platform.ProjectRepositoryApi;
import com.streamx.cli.platform.generated.model.GitCommit;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;
import picocli.CommandLine;

@CommandLine.Command(
    name = "commits",
    header = "List the latest commits from the connected repository"
)
public class CommitsCommand extends AbstractCommand<List<GitCommit>> {
  @CommandLine.Mixin
  ProjectScopedOptions scope;

  @CommandLine.Option(
      names = {"-q", "--quiet"},
      description = "Only display full commit IDs, one per line (for piping to xargs)"
  )
  public boolean quiet;

  @CommandLine.Option(
      names = {"--limit"},
      description = "Limit the number of commits to display"
  )
  public Integer limit;

  @CommandLine.Option(
      names = "--since",
      paramLabel = "<duration>",
      description = "Show commits from the last specified duration (e.g. 30m, 2h, 7d)",
      converter = DurationConverter.class
  )
  public Duration since;

  @Override
  public String getTextOutput(CommandResult<List<GitCommit>> result) {
    List<GitCommit> commits = result.getData();

    if (quiet) {
      return commits.stream()
          .map(GitCommit::getCommitId)
          .collect(Collectors.joining("\n"));
    }

    if (commits.isEmpty()) {
      return msg.projectCommitsListEmpty();
    }

    return TextTable.render(
        List.of("COMMIT ID", "AUTHOR", "MESSAGE", "COMMITTED AT"),
        commits.stream()
            .map(commit -> Arrays.asList(
                commit.getCommitId().substring(0, 7),
                commit.getAuthorEmail(),
                commit.getMessage(),
                formatTimestamp(commit.getCommittedAt())
            ))
            .toList());
  }

  @Override
  public CommandResult<List<GitCommit>> runCommand() {
    PlatformContext.OrgProject context = PlatformContext
        .orgAndProject(scope.orgId, scope.projectId);

    try (PlatformClients client = PlatformClients.fromConfig()) {
      return new CommandResult<>(new ProjectRepositoryApi(client)
          .commits(context.org(), context.project(), limit, since));
    }
  }

  private String formatTimestamp(String timestamp) {
    if (timestamp == null) {
      return null;
    }
    try {
      return OffsetDateTime.parse(timestamp).withNano(0)
          .format(DateTimeFormatter.ISO_OFFSET_DATE_TIME);
    } catch (DateTimeParseException e) {
      return timestamp;
    }
  }
}
