package com.streamx.cli.commands.project.update;

import static com.streamx.cli.i18n.MessageProvider.msg;

import com.streamx.cli.framework.AbstractCommand;
import com.streamx.cli.framework.CliException;
import com.streamx.cli.framework.CommandResult;
import com.streamx.cli.framework.StreamxHelp;
import com.streamx.cli.platform.OrgIdCompletionCandidates;
import com.streamx.cli.platform.PlatformClients;
import com.streamx.cli.platform.PlatformContext;
import com.streamx.cli.platform.ProjectIdCompletionCandidates;
import com.streamx.cli.platform.ProjectsApi;
import com.streamx.cli.platform.generated.model.Project;
import picocli.CommandLine;

@CommandLine.Command(
    name = "update",
    header = "Update a project's name or description"
)
public class UpdateCommand extends AbstractCommand<Project> {

  @CommandLine.Option(
      names = "--org",
      paramLabel = "<orgId>",
      description = {"Organization ID", StreamxHelp.ORG_DEFAULT, StreamxHelp.ORG_ENV},
      completionCandidates = OrgIdCompletionCandidates.class
  )
  public String orgId;

  @CommandLine.Parameters(
      index = "0",
      arity = "0..1",
      description = {"Project ID", StreamxHelp.PROJECT_DEFAULT, StreamxHelp.PROJECT_ENV},
      completionCandidates = ProjectIdCompletionCandidates.class
  )
  public String projectId;

  @CommandLine.Option(names = {"-n", "--name"}, description = "New project name")
  public String name;

  @CommandLine.Option(names = {"-d", "--description"}, description = "New project description")
  public String description;

  @Override
  public String getTextOutput(CommandResult<Project> result) {
    return msg.projectUpdated(projectId);
  }

  @Override
  public CommandResult<Project> runCommand() {
    PlatformContext.OrgProject context = PlatformContext.orgAndProject(orgId, projectId);
    orgId = context.org();
    projectId = context.project();
    if (name == null && description == null) {
      throw new CliException(msg.projectUpdateNothingToDo());
    }

    try (PlatformClients client = PlatformClients.fromConfig()) {
      ProjectsApi projects = new ProjectsApi(client);

      Project current = projects.get(orgId, projectId);
      String newName = name != null ? name : current.getName();
      String newDescription = description != null ? description : current.getDescription();

      return new CommandResult<>(projects.update(orgId, projectId, newName, newDescription));
    }
  }
}
