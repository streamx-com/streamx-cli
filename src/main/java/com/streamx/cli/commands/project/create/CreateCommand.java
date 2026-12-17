package com.streamx.cli.commands.project.create;

import static com.streamx.cli.i18n.MessageProvider.msg;

import com.streamx.cli.commands.project.RepositoryOptions;
import com.streamx.cli.commands.project.domains.DomainsSupport;
import com.streamx.cli.framework.AbstractCommand;
import com.streamx.cli.framework.CommandResult;
import com.streamx.cli.framework.StreamxHelp;
import com.streamx.cli.platform.ClusterIdCompletionCandidates;
import com.streamx.cli.platform.OrgIdCompletionCandidates;
import com.streamx.cli.platform.PlatformClients;
import com.streamx.cli.platform.PlatformContext;
import com.streamx.cli.platform.ProjectsApi;
import com.streamx.cli.platform.ProjectsApi.RepositorySettings;
import com.streamx.cli.platform.generated.model.Project;
import java.util.List;
import picocli.CommandLine;

@CommandLine.Command(
    name = "create",
    header = "Create a project",
    footer = {
        "",
        "Examples:",
        "  streamx project create shop",
        "  streamx project create shop --domains shop=shop.example.com"
    }
)
public class CreateCommand extends AbstractCommand<Project> {

  @CommandLine.Option(
      names = "--org",
      paramLabel = "<orgId>",
      description = {"Organization ID", StreamxHelp.ORG_DEFAULT, StreamxHelp.ORG_ENV},
      completionCandidates = OrgIdCompletionCandidates.class
  )
  public String orgId;

  @CommandLine.Parameters(
      index = "0",
      description = "Project name"
  )
  public String name;

  @CommandLine.Option(
      names = {"-d", "--description"},
      description = "Project description"
  )
  public String description;

  @CommandLine.ArgGroup(exclusive = false)
  public RepositoryOptions repository;

  @CommandLine.Option(
      names = "--clusters",
      split = ",",
      paramLabel = "<clusterId>",
      description = "Comma-separated cluster IDs to enable for the project",
      completionCandidates = ClusterIdCompletionCandidates.class
  )
  public List<String> clusters;

  @CommandLine.Option(
      names = "--domains",
      split = ",",
      paramLabel = "<id=domain>",
      description = "Initial domains, for example shop=shop.example.com,blog=blog.example.com. "
          + "Replaces the repository's domain selection."
  )
  public List<String> domains;

  @Override
  public String getTextOutput(CommandResult<Project> result) {
    Project project = result.getData();
    return msg.projectCreated(name, project.getId());
  }

  @Override
  public CommandResult<Project> runCommand() {
    orgId = PlatformContext.requireOrg(orgId);
    RepositorySettings repositorySettings = repository == null ? null
        : repository.settings();
    try (PlatformClients client = PlatformClients.fromConfig()) {
      return new CommandResult<>(new ProjectsApi(client)
          .create(orgId, name, description, repositorySettings, clusters,
              domains == null ? null : DomainsSupport.parseDomains(domains)));
    }
  }
}
