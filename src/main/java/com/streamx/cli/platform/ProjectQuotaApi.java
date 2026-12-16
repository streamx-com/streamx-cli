package com.streamx.cli.platform;

import com.streamx.cli.platform.generated.api.ProjectQuotaResourceApi;
import com.streamx.cli.platform.generated.model.ProjectQuotaIncreaseRequest;
import com.streamx.cli.platform.generated.model.ProjectQuotaItem;
import java.util.Comparator;
import java.util.List;

public class ProjectQuotaApi {
  private final PlatformClients clients;
  private final ProjectQuotaResourceApi api;

  public ProjectQuotaApi(PlatformClients clients) {
    this.clients = clients;
    this.api = clients.api(ProjectQuotaResourceApi.class);
  }

  public List<ProjectQuotaItem> quotaItems(String orgId, String projectId) {
    return clients.callList(
            () -> api.listQuotaItems(orgId, projectId, null, null), ProjectQuotaItem.class)
        .stream()
        .sorted(Comparator.comparing(
            ProjectQuotaItem::getName, Comparator.nullsLast(String::compareTo)))
        .toList();
  }

  public List<ProjectQuotaItem> quotaItemsWithThreshold(
      String orgId, String projectId, double threshold) {
    return clients.callList(
            () -> api.listQuotaItems(orgId, projectId, null, null), ProjectQuotaItem.class)
        .stream()
        .filter((quotaItem) -> {
          int used = Integer.parseInt(quotaItem.getUsed());
          int max = Integer.parseInt(quotaItem.getMax());

          if (max == 0) {
            return used > 0 || threshold == 0;
          }

          double currentUsage = (double) used / max;
          return currentUsage >= threshold;
        })
        .sorted(Comparator.comparing(
            ProjectQuotaItem::getName, Comparator.nullsLast(String::compareTo)))
        .toList();
  }

  public ProjectQuotaItem quotaItem(String orgId, String projectId, String quotaItemName) {
    return clients.callList(
            () -> api.listQuotaItems(orgId, projectId, null, null), ProjectQuotaItem.class)
        .stream()
        .filter(quotaItem -> quotaItem.getName().equals(quotaItemName))
        .findFirst()
        .orElse(null);
  }

  public void requestQuotaIncrease(String orgId, String projectId, String quotaItemName,
      Integer newQuotaLimit, String increaseBusinessJustification) {
    ProjectQuotaIncreaseRequest body = new ProjectQuotaIncreaseRequest()
        .quotaItemName(quotaItemName)
        .newQuotaLimit(newQuotaLimit)
        .increaseBusinessJustification(increaseBusinessJustification);

    clients.call(() -> api.requestQuotaIncrease(orgId, projectId, body, null, null));
  }
}

