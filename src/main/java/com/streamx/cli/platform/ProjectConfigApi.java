package com.streamx.cli.platform;

import com.streamx.cli.platform.generated.api.ProjectConfigChangesResourceApi;
import com.streamx.cli.platform.generated.api.ProjectConfigResourceApi;
import com.streamx.cli.platform.generated.model.CloudConfigDiffPathRequest;
import com.streamx.cli.platform.generated.model.CloudConfigDiffResponse;
import com.streamx.cli.platform.generated.model.CloudConfigSpec;
import com.streamx.cli.platform.generated.model.DiscardOperationsRequest;
import com.streamx.cli.platform.generated.model.ValidationResult;
import java.util.List;

public class ProjectConfigApi {

  private final PlatformClients clients;
  private final ProjectConfigResourceApi config;
  private final ProjectConfigChangesResourceApi changes;

  public ProjectConfigApi(PlatformClients clients) {
    this.clients = clients;
    this.config = clients.api(ProjectConfigResourceApi.class);
    this.changes = clients.api(ProjectConfigChangesResourceApi.class);
  }

  public CloudConfigSpec live(String orgId, String projectId) {
    return clients.call(
        () -> config.getProjectConfigLive(orgId, projectId, null, null), CloudConfigSpec.class);
  }

  public CloudConfigSpec desired(String orgId, String projectId) {
    return clients.call(
        () -> config.getProjectConfigDesired(orgId, projectId, null, null), CloudConfigSpec.class);
  }

  public CloudConfigDiffResponse changes(String orgId, String projectId, String path) {
    if (path == null) {
      return clients.call(
          () -> changes.listProjectConfigChanges(orgId, projectId, null, null),
          CloudConfigDiffResponse.class);
    }
    CloudConfigDiffPathRequest request = new CloudConfigDiffPathRequest().path(path);
    return clients.call(
        () -> changes.filterProjectConfigChanges(orgId, projectId, request, null, null),
        CloudConfigDiffResponse.class);
  }

  public ValidationResult validate(String orgId, String projectId) {
    return clients.call(
        () -> changes.validateProjectConfigChanges(orgId, projectId, null, null),
        ValidationResult.class);
  }

  public void discardPaths(String orgId, String projectId, String revision, List<String> paths) {
    discardSelected(orgId, projectId,
        new DiscardOperationsRequest().revision(revision).paths(paths));
  }

  public void discardIndexes(String orgId, String projectId, String revision,
      List<Integer> indexes) {
    discardSelected(orgId, projectId,
        new DiscardOperationsRequest().revision(revision).indexes(indexes));
  }

  private void discardSelected(String orgId, String projectId, DiscardOperationsRequest request) {
    clients.call(
        () -> changes.discardProjectConfigOperations(orgId, projectId, request, null, null));
  }

  public void discard(String orgId, String projectId) {
    clients.call(() -> changes.discardProjectConfigChanges(orgId, projectId, null, null));
  }

  public CloudConfigSpec apply(String orgId, String projectId) {
    return clients.call(
        () -> changes.applyProjectConfigChanges(orgId, projectId, null, null),
        CloudConfigSpec.class);
  }
}
