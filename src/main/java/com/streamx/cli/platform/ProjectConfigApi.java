package com.streamx.cli.platform;

import com.fasterxml.jackson.databind.JsonNode;
import com.streamx.cli.platform.generated.api.ProjectConfigChangesResourceApi;
import com.streamx.cli.platform.generated.api.ProjectConfigResourceApi;
import com.streamx.cli.platform.generated.model.CloudConfigDiffPathRequest;

public class ProjectConfigApi {

  private final PlatformClients clients;
  private final ProjectConfigResourceApi config;
  private final ProjectConfigChangesResourceApi changes;

  public ProjectConfigApi(PlatformClients clients) {
    this.clients = clients;
    this.config = clients.api(ProjectConfigResourceApi.class);
    this.changes = clients.api(ProjectConfigChangesResourceApi.class);
  }

  public JsonNode live(String orgId, String projectId) {
    return clients.call(
        () -> config.getProjectConfigLive(orgId, projectId, null, null), JsonNode.class);
  }

  public JsonNode desired(String orgId, String projectId) {
    return clients.call(
        () -> config.getProjectConfigDesired(orgId, projectId, null, null), JsonNode.class);
  }

  public JsonNode changes(String orgId, String projectId, String path) {
    if (path == null) {
      return clients.call(
          () -> changes.listProjectConfigChanges(orgId, projectId, null, null), JsonNode.class);
    }
    CloudConfigDiffPathRequest request = new CloudConfigDiffPathRequest().path(path);
    return clients.call(
        () -> changes.filterProjectConfigChanges(orgId, projectId, request, null, null),
        JsonNode.class);
  }

  public void discard(String orgId, String projectId) {
    clients.call(() -> changes.discardProjectConfigChanges(orgId, projectId, null, null));
  }

  public JsonNode apply(String orgId, String projectId) {
    return clients.call(
        () -> changes.applyProjectConfigChanges(orgId, projectId, null, null), JsonNode.class);
  }
}
