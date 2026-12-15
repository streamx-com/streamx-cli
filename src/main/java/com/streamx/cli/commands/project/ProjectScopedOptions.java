package com.streamx.cli.commands.project;

import com.streamx.cli.framework.StreamxHelp;
import com.streamx.cli.platform.OrgIdCompletionCandidates;
import com.streamx.cli.platform.ProjectIdCompletionCandidates;
import picocli.CommandLine;

/** The org/project selectors shared by project subcommands. */
public class ProjectScopedOptions {

  @CommandLine.Option(
      names = "--org",
      paramLabel = "<orgId>",
      description = {"Organization ID", StreamxHelp.ORG_DEFAULT, StreamxHelp.ORG_ENV},
      completionCandidates = OrgIdCompletionCandidates.class
  )
  public String orgId;

  @CommandLine.Option(
      names = "--project",
      paramLabel = "<projectId>",
      description = {"Project ID", StreamxHelp.PROJECT_DEFAULT, StreamxHelp.PROJECT_ENV},
      completionCandidates = ProjectIdCompletionCandidates.class
  )
  public String projectId;
}
