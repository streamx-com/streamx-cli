package com.streamx.cli.commands.completion;

import com.streamx.cli.framework.AbstractCommand;
import com.streamx.cli.framework.CommandResult;
import com.streamx.cli.platform.Cluster;
import com.streamx.cli.platform.OrganizationClustersApi;
import com.streamx.cli.platform.PlatformClients;
import com.streamx.cli.platform.PlatformContext;
import com.streamx.cli.platform.ProjectConfigApi;
import com.streamx.cli.platform.generated.model.CloudConfigDiffResponse;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import picocli.CommandLine;

@CommandLine.Command(
    name = "__complete-cluster-ids",
    hidden = true,
    header = "Internal: list cluster IDs for shell completion"
)
public class CompleteClusterIdsCommand extends AbstractCommand<List<String>> {

  @CommandLine.Parameters(index = "0", arity = "0..1", description = "Organization ID")
  public String orgId;

  // Project commands pass an empty argument to select the current project.
  // Project creation omits this argument and uses the organization instead.
  @CommandLine.Parameters(index = "1", arity = "0..1", description = "Project ID")
  String projectId;

  @CommandLine.Option(names = "--staged", hidden = true)
  boolean staged;

  @CommandLine.Option(names = "--exclude", split = ",", hidden = true)
  Set<String> excluded = new HashSet<>();

  @Override
  public CommandResult<List<String>> runCommand() {
    try (PlatformClients client = PlatformClients.completion()) {
      return new CommandResult<>(clusterIds(client)
          .filter(id -> !excluded.contains(id))
          .distinct()
          .sorted()
          .toList());
    } catch (RuntimeException anyFailure) {
      return new CommandResult<>(List.of());
    }
  }

  private Stream<String> clusterIds(PlatformClients client) {
    OrganizationClustersApi clusters = new OrganizationClustersApi(client);
    if (projectId == null && !staged) {
      return clusters.list(PlatformContext.requireOrg(orgId)).stream().map(Cluster::id);
    }

    PlatformContext.OrgProject project = PlatformContext.orgAndProject(orgId,
        projectId == null || projectId.isBlank() ? null : projectId);
    if (!staged) {
      return clusters.listAvailableProjectClusters(project.org(), project.project())
          .stream().map(Cluster::id);
    }

    CloudConfigDiffResponse diff = new ProjectConfigApi(client)
        .changes(project.org(), project.project(), "/clusters");
    if (diff.getStaged() == null || diff.getStaged().getClusters() == null) {
      return Stream.empty();
    }
    return diff.getStaged().getClusters().entrySet().stream()
        .filter(entry -> entry.getValue() != null
            && Boolean.TRUE.equals(entry.getValue().getEnabled()))
        .map(Map.Entry::getKey);
  }

  @Override
  public String getTextOutput(CommandResult<List<String>> result) {
    return String.join("\n", result.getData());
  }
}
