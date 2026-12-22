package com.streamx.cli.commands.project;

import static com.streamx.cli.i18n.MessageProvider.msg;
import static org.assertj.core.api.Assertions.assertThat;

import com.streamx.cli.platform.AccessTokens;
import com.streamx.cli.platform.PlatformConfig;
import com.streamx.cli.test.CliBaseIT;
import io.quarkus.test.junit.QuarkusTest;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

@QuarkusTest
class ProjectClustersCommandIT extends CliBaseIT {

  private static final String ORG = "so-testorg";
  private static final String PROJECT = "so-org-web-a1b2c";
  private static final String CLUSTERS_PATH =
      "/api/v1/organizations/" + ORG + "/projects/" + PROJECT + "/clusters";

  private StubProjectServer platform;

  @BeforeEach
  void setUp() throws IOException {
    platform = new StubProjectServer();

    Properties properties = new Properties();
    properties.setProperty(PlatformConfig.STREAMX_PLATFORM_URL, platform.getUrl());
    Path configFile = getConfigPath();
    Files.createDirectories(configFile.getParent());
    try (OutputStream out = Files.newOutputStream(configFile)) {
      properties.store(out, null);
    }

    setEnv(AccessTokens.STREAMX_PLATFORM_TOKEN, "test-access-token");
  }

  @AfterEach
  void tearDown() throws IOException {
    if (platform != null) {
      platform.close();
    }
    clearEnv(AccessTokens.STREAMX_PLATFORM_TOKEN);
    Files.deleteIfExists(streamxHome.resolve("contexts/default/current-org"));
    Files.deleteIfExists(streamxHome.resolve("contexts/default/current-project"));
  }

  @Test
  void shouldListOnlyEnabledProjectClustersByDefault() throws Exception {
    ProcessResult result =
        exec("project", "clusters", "list", "--org", ORG, "--project", PROJECT);

    result.assertSuccess();
    assertThat(platform.getRequests()).containsExactly("GET " + CLUSTERS_PATH + "/enabled");
    assertThat(result.stdout()).contains("ID", "TYPE", "NAME", "processing-eu-central")
        .doesNotContain("edge-us-east");
  }

  @Test
  void shouldListAllAvailableProjectClustersWithAllOption() throws Exception {
    ProcessResult result =
        exec("project", "clusters", "list", "--all", "--org", ORG, "--project", PROJECT);

    result.assertSuccess();
    assertThat(platform.getRequests()).containsExactly("GET " + CLUSTERS_PATH);
    assertThat(result.stdout()).contains("processing-eu-central", "edge-us-east");
  }

  @Test
  void shouldListProjectClustersFromContext() throws Exception {
    exec("context", "org", "use", ORG).assertSuccess();
    exec("context", "project", "use", PROJECT).assertSuccess();

    ProcessResult result = exec("project", "clusters", "list", "-q");

    result.assertSuccess();
    assertThat(platform.getRequests()).containsExactly("GET " + CLUSTERS_PATH + "/enabled");
    assertThat(result.stdout()).isEqualTo("processing-eu-central\n");
  }

  @Test
  void shouldStageClusterSelectionWithoutFetchingAvailableClusters() throws Exception {
    ProcessResult result = exec("project", "clusters", "set",
        "processing-eu-central,edge-us-east", "--org", ORG, "--project", PROJECT);

    result.assertSuccess();
    assertThat(platform.getRequests()).containsExactly("PATCH " + CLUSTERS_PATH);
    assertThat(platform.getRequestBodies().getFirst())
        .isEqualTo("[\"processing-eu-central\",\"edge-us-east\"]");
    assertThat(result.stderr().lines()).containsSequence(
        "Staged clusters for project '" + PROJECT + "': processing-eu-central, edge-us-east.",
        "Review staged changes with 'streamx project config changes show'.");
  }

  @Test
  void shouldStageUnavailableClusterInSelection() throws Exception {
    ProcessResult result = exec("project", "clusters", "set",
        "edge-us-east,missing", "--org", ORG, "--project", PROJECT);

    result.assertSuccess();
    assertThat(platform.getRequests()).containsExactly("PATCH " + CLUSTERS_PATH);
    assertThat(platform.getRequestBodies()).containsExactly("[\"edge-us-east\",\"missing\"]");
  }

  @Test
  void shouldRejectEmptyClusterId() throws Exception {
    ProcessResult result = exec("project", "clusters", "set",
        "edge-us-east,,missing", "--org", ORG, "--project", PROJECT);

    result.assertExitCode(1);
    assertThat(result.stderr()).contains(msg.projectClusterIdRequired());
    assertThat(platform.getRequests()).isEmpty();
  }

  @Test
  void shouldRequireAtLeastOneClusterForSet() throws Exception {
    ProcessResult result =
        exec("project", "clusters", "set", "--org", ORG, "--project", PROJECT);

    result.assertExitCode(2);
    assertThat(result.stderr()).contains("<clusterId>");
    assertThat(platform.getRequests()).isEmpty();
  }

  @Test
  void shouldStageAnEmptyClusterListWithClear() throws Exception {
    ProcessResult result =
        exec("project", "clusters", "set", "--clear", "--org", ORG, "--project", PROJECT);

    result.assertSuccess();
    assertThat(platform.getRequests()).containsExactly("PATCH " + CLUSTERS_PATH);
    assertThat(platform.getRequestBodies()).containsExactly("[]");
    assertThat(result.stderr()).contains(msg.projectClustersCleared(PROJECT));
  }

  @Test
  void shouldRejectClearWithClusterIds() throws Exception {
    ProcessResult result = exec("project", "clusters", "set", "--clear",
        "edge-us-east", "--org", ORG, "--project", PROJECT);

    result.assertExitCode(2);
    assertThat(platform.getRequests()).isEmpty();
  }

  @Test
  void shouldShowProjectSelectorsInEnableAndDisableHelp() throws Exception {
    for (String command : new String[]{"enable", "disable"}) {
      ProcessResult help = exec("project", "clusters", command, "--help");
      assertThat(help.stdout()).contains("--org=<orgId>", "--project=<projectId>", "<clusterId>");
    }
    assertThat(platform.getRequests()).isEmpty();
  }

  @Test
  void shouldStageTwoClusterChangesWithSeparatePatches() throws Exception {
    ProcessResult enable = exec("project", "clusters", "enable",
        "edge-us-east", "--org", ORG, "--project", PROJECT);
    ProcessResult disable = exec("project", "clusters", "disable",
        "processing-eu-central", "--org", ORG, "--project", PROJECT);

    enable.assertSuccess();
    disable.assertSuccess();
    assertThat(enable.stderr()).contains(msg.projectClusterEnabled("edge-us-east", PROJECT));
    assertThat(disable.stderr())
        .contains(msg.projectClusterDisabled("processing-eu-central", PROJECT));
    assertThat(platform.getRequests()).containsExactly(
        "PATCH " + CLUSTERS_PATH + "/edge-us-east",
        "PATCH " + CLUSTERS_PATH + "/processing-eu-central");
    assertThat(platform.getRequestBodies()).containsExactly("true", "false");

    ProcessResult live = exec("project", "clusters", "list", "--org", ORG, "--project", PROJECT);
    live.assertSuccess();
    assertThat(live.stdout()).contains("processing-eu-central").doesNotContain("edge-us-east");
  }

  @Test
  void shouldReportInvalidClusterInputWithoutClaimingItWasStaged() throws Exception {
    platform.failWith(400, """
        {"errorCode":400,"errorMessage":"Validation failed","violations":[
          {"field":"clusterId","message":"Invalid cluster ID"}
        ]}
        """);

    ProcessResult result = exec("project", "clusters", "enable",
        "invalid-", "--org", ORG, "--project", PROJECT);

    result.assertExitCode(1);
    assertThat(result.stderr()).contains("Invalid cluster ID")
        .doesNotContain(msg.projectClusterEnabled("invalid-", PROJECT));
    assertThat(platform.getRequests()).containsExactly("PATCH " + CLUSTERS_PATH + "/invalid-");
  }

  @Test
  void shouldStageEnablingAndDisablingAnUnavailableCluster() throws Exception {
    exec("project", "clusters", "enable", "missing", "--org", ORG, "--project", PROJECT)
        .assertSuccess();
    exec("project", "clusters", "disable", "missing", "--org", ORG, "--project", PROJECT)
        .assertSuccess();

    assertThat(platform.getRequests()).containsExactly(
        "PATCH " + CLUSTERS_PATH + "/missing", "PATCH " + CLUSTERS_PATH + "/missing");
    assertThat(platform.getRequestBodies()).containsExactly("true", "false");
  }

  @Test
  void shouldCompleteProjectClustersAndExcludeAlreadySelectedIds() throws Exception {
    ProcessResult result = exec("__complete-cluster-ids", ORG, PROJECT,
        "--exclude=edge-us-east,other");

    result.assertSuccess();
    assertThat(result.stdout().strip()).isEqualTo("processing-eu-central");
    assertThat(platform.getRequests()).containsExactly("GET " + CLUSTERS_PATH);
  }

  @Test
  void shouldUseCurrentProjectOnlyForProjectClusterCommands() throws Exception {
    exec("context", "org", "use", ORG).assertSuccess();
    exec("context", "project", "use", PROJECT).assertSuccess();

    exec("__complete-cluster-ids", "", "").assertSuccess();
    exec("__complete-cluster-ids", "").assertSuccess();

    assertThat(platform.getRequests()).containsExactly(
        "GET " + CLUSTERS_PATH, "GET /api/v1/organizations/" + ORG + "/clusters");
  }

  @Test
  void shouldCompleteOnlyEnabledStagedClustersEvenWhenUnavailable() throws Exception {
    platform.failWith(200, """
        {"staged":{"clusters":{
          "unavailable":{"enabled":true},
          "edge-us-east":{"enabled":false},
          "pending":{"enabled":true},
          "unset":{}
        }}}
        """);

    ProcessResult result = exec("__complete-cluster-ids", "--staged", ORG, PROJECT);

    result.assertSuccess();
    assertThat(result.stdout().lines()).containsExactly("pending", "unavailable");
    assertThat(platform.getRequests()).containsExactly("POST /api/v1/organizations/" + ORG
        + "/projects/" + PROJECT + "/config/changes/filter");
    assertThat(platform.getRequestBodies()).containsExactly("{\"path\":\"/clusters\"}");
  }

  @Test
  void shouldRemainSilentWhenThereIsNoStagedSelection() throws Exception {
    platform.failWith(200, "{\"staged\":{}}");
    ProcessResult result = exec("__complete-cluster-ids", "--staged", ORG, PROJECT);

    result.assertSuccess();
    assertThat(result.stdout()).isBlank();
    assertThat(result.stderr()).isBlank();
  }

  @Test
  void completeClusterIdsListsOrgClusters() throws Exception {
    ProcessResult result = exec("__complete-cluster-ids", ORG);

    result.assertSuccess();
    assertThat(result.stdout().strip().lines())
        .containsExactly("edge-us-east", "processing-eu-central");
  }

  @Test
  void completeClusterIdsFallsBackToCurrentOrg() throws Exception {
    exec("context", "org", "use", ORG).assertSuccess();

    ProcessResult result = exec("__complete-cluster-ids");

    result.assertSuccess();
    assertThat(result.stdout().strip().lines())
        .containsExactly("edge-us-east", "processing-eu-central");
  }
}
