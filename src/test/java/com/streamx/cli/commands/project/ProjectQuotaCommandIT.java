package com.streamx.cli.commands.project;

import static com.streamx.cli.i18n.MessageProvider.msg;
import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.streamx.cli.platform.AccessTokens;
import com.streamx.cli.platform.PlatformConfig;
import com.streamx.cli.test.CliBaseIT;
import io.quarkus.test.junit.QuarkusTest;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Properties;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

@QuarkusTest
class ProjectQuotaCommandIT extends CliBaseIT {

  private static final String ORG = "so-testorg";
  private static final String PROJECT = "so-org-web-a1b2c";
  private static final String QUOTA_PATH =
      "/api/v1/organizations/" + ORG + "/projects/" + PROJECT + "/quota";
  private static final String QUOTA_ITEM = "count/clusteritems.streamx.com";
  private static final String JUSTIFICATION = "Add clusters for the production rollout";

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
  void shouldShowProjectQuotaItems() throws Exception {
    ProcessResult result = exec("project", "quota", "list", "--project", PROJECT, "--org", ORG);

    result.assertSuccess();
    assertThat(platform.getRequests()).containsExactly("GET " + QUOTA_PATH);
    assertThat(result.stdout()).contains("NAME", "USED", "MAX", "STATUS");
    assertThat(quotaRows(result)).contains(
        List.of("count/clusteritems.streamx.com", "4", "4", "Quota reached"),
        List.of("count/configmapitems.streamx.com", "6", "5", "Quota exceeded"),
        List.of("count/serviceunititems.streamx.com", "4", "100", "Within quota"));
  }

  @Test
  void shouldShowQuotaForCurrentProject() throws Exception {
    exec("context", "org", "use", ORG).assertSuccess();
    exec("context", "project", "use", PROJECT).assertSuccess();

    ProcessResult result = exec("project", "quota", "list");

    result.assertSuccess();
    assertThat(platform.getRequests()).containsExactly("GET " + QUOTA_PATH);
    assertThat(result.stdout()).contains("NAME", "USED", "MAX", "STATUS");
    assertThat(quotaRows(result)).contains(
        List.of("count/clusteritems.streamx.com", "4", "4", "Quota reached"),
        List.of("count/configmapitems.streamx.com", "6", "5", "Quota exceeded"),
        List.of("count/serviceunititems.streamx.com", "4", "100", "Within quota"));
  }

  @Test
  void shouldShowDashesWhenQuotaUsageIsMissing() throws Exception {
    platform.returnQuotaItems("""
        [
          {"name":"count/clusteritems.streamx.com","used":null,"max":"4"}
        ]
        """);

    ProcessResult result = exec("project", "quota", "list", "--project", PROJECT, "--org", ORG);

    result.assertSuccess();
    assertThat(quotaRows(result)).containsExactly(List.of(QUOTA_ITEM, "-", "4", "-"));
  }

  @Test
  void shouldShowMessageWhenProjectHasNoQuotaItems() throws Exception {
    platform.returnNoQuotaItems();

    ProcessResult result = exec("project", "quota", "list", "--project", PROJECT, "--org", ORG);

    result.assertSuccess();
    assertThat(platform.getRequests()).containsExactly("GET " + QUOTA_PATH);
    assertThat(result.stdout().strip()).isEqualTo(msg.projectQuotaItemsListEmpty());
  }

  @Test
  void shouldShowOnlyQuotaItemsAtOrAboveUsageThreshold() throws Exception {
    platform.returnQuotaItems("""
        [
          {"name":"count/serviceunititems.streamx.com","used":"4","max":"100"},
          {"name":"count/clusteritems.streamx.com","used":"3","max":"4"},
          {"name":"count/configmapitems.streamx.com","used":"6","max":"5"},
          {"name":"count/endpointitems.streamx.com","used":"0","max":"0"},
          {"name":"count/routeitems.streamx.com","used":"1","max":"0"}
        ]
        """);

    ProcessResult result = exec("project", "quota", "list", "--project", PROJECT, "--org", ORG,
        "--usage-threshold", "0.75");

    result.assertSuccess();
    assertThat(platform.getRequests()).containsExactly("GET " + QUOTA_PATH);
    assertThat(result.stdout()).contains("NAME", "USED", "MAX", "STATUS");
    assertThat(quotaRows(result)).containsExactly(
        List.of("count/clusteritems.streamx.com", "3", "4", "Within quota"),
        List.of("count/configmapitems.streamx.com", "6", "5", "Quota exceeded"),
        List.of("count/routeitems.streamx.com", "1", "0", "Quota exceeded"));
  }

  @Test
  void shouldIncludeUnusedQuotaWithZeroLimitAtZeroThreshold() throws Exception {
    platform.returnQuotaItems("""
        [
          {"name":"count/clusteritems.streamx.com","used":"0","max":"0"}
        ]
        """);

    ProcessResult result = exec("project", "quota", "list", "--project", PROJECT, "--org", ORG,
        "--usage-threshold", "0");

    result.assertSuccess();
    assertThat(quotaRows(result)).containsExactly(List.of(QUOTA_ITEM, "0", "0", "Quota reached"));
  }

  @Test
  void shouldShowMessageWhenNoQuotaItemsMeetUsageThreshold() throws Exception {
    platform.returnQuotaItems("""
        [
          {"name":"count/serviceunititems.streamx.com","used":"4","max":"100"},
          {"name":"count/clusteritems.streamx.com","used":"3","max":"4"}
        ]
        """);

    ProcessResult result = exec("project", "quota", "list", "--project", PROJECT, "--org", ORG,
        "--usage-threshold", "0.8");

    result.assertSuccess();
    assertThat(platform.getRequests()).containsExactly("GET " + QUOTA_PATH);
    assertThat(result.stdout().strip()).isEqualTo(msg.projectQuotaNoItemsWithinThreshold());
  }

  @ParameterizedTest
  @ValueSource(strings = {"-0.1", "1.1"})
  void shouldRejectUsageThresholdOutsideRange(String threshold) throws Exception {
    ProcessResult result = exec("project", "quota", "list", "--project", PROJECT, "--org", ORG,
        "--usage-threshold=" + threshold);

    result.assertExitCode(1);
    assertThat(result.stderr()).contains(msg.projectQuotaThresholdMustBeFrom0To1());
    assertThat(platform.getRequests()).isEmpty();
  }

  @Test
  void shouldShowProjectQuotaAsJson() throws Exception {
    ProcessResult result = exec("project", "quota", "list", "--project", PROJECT, "--org", ORG,
        "--output", "json");

    result.assertSuccess();
    assertThat(platform.getRequests()).containsExactly("GET " + QUOTA_PATH);
    ObjectMapper mapper = new ObjectMapper();
    assertThat(mapper.readTree(result.stdout())).isEqualTo(mapper.readTree("""
        [
          {"name":"count/clusteritems.streamx.com","used":"4","max":"4"},
          {"name":"count/configmapitems.streamx.com","used":"6","max":"5"},
          {"name":"count/serviceunititems.streamx.com","used":"4","max":"100"}
        ]
        """));
  }

  @Test
  void shouldCompleteQuotaItemNamesForExplicitOrgAndProject() throws Exception {
    ProcessResult result = exec("__complete-quota-item-names", ORG, PROJECT);

    result.assertSuccess();
    assertThat(platform.getRequests()).containsExactly("GET " + QUOTA_PATH);
    assertThat(result.stdout().lines()).containsExactly(
        QUOTA_ITEM, "count/configmapitems.streamx.com", "count/serviceunititems.streamx.com");
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void shouldCompleteQuotaItemNamesForCurrentOrgAndProject(boolean passEmptyArguments)
      throws Exception {
    exec("context", "org", "use", ORG).assertSuccess();
    exec("context", "project", "use", PROJECT).assertSuccess();

    ProcessResult result = passEmptyArguments
        ? exec("__complete-quota-item-names", "", "")
        : exec("__complete-quota-item-names");

    result.assertSuccess();
    assertThat(platform.getRequests()).containsExactly("GET " + QUOTA_PATH);
    assertThat(result.stdout().lines()).containsExactly(
        QUOTA_ITEM, "count/configmapitems.streamx.com", "count/serviceunititems.streamx.com");
  }

  @Test
  void shouldReturnNoQuotaItemCompletionsForEmptyQuotaList() throws Exception {
    platform.returnNoQuotaItems();

    ProcessResult result = exec("__complete-quota-item-names", ORG, PROJECT);

    result.assertSuccess();
    assertThat(platform.getRequests()).containsExactly("GET " + QUOTA_PATH);
    assertThat(result.stdout()).isEmpty();
  }

  @Test
  void shouldReturnNoQuotaItemCompletionsWhenLookupFails() throws Exception {
    platform.failWith(500, "Internal server error");

    ProcessResult result = exec("__complete-quota-item-names", ORG, PROJECT);

    result.assertSuccess();
    assertThat(platform.getRequests()).containsExactly("GET " + QUOTA_PATH);
    assertThat(result.stdout()).isEmpty();
  }

  @Test
  void shouldSubmitQuotaIncreaseRequest() throws Exception {
    ProcessResult result = exec("project", "quota", "request-increase", QUOTA_ITEM,
        "--org", ORG, "--project", PROJECT, "--limit", "8", "--justification", JUSTIFICATION);

    result.assertSuccess();
    assertThat(result.stderr()).contains(msg.projectQuotaIncreaseRequestSubmitted());
    assertThat(platform.getRequests()).containsExactly(
        "GET " + QUOTA_PATH, "POST " + QUOTA_PATH + "/increase-request");
    ObjectMapper mapper = new ObjectMapper();
    assertThat(mapper.readTree(platform.getRequestBodies().getLast()))
        .isEqualTo(mapper.readTree("""
            {
              "quotaItemName": "%s",
              "newQuotaLimit": 8,
              "increaseBusinessJustification": "%s"
            }
            """.formatted(QUOTA_ITEM, JUSTIFICATION)));
  }

  @Test
  void shouldSubmitQuotaIncreaseRequestForCurrentProject() throws Exception {
    exec("context", "org", "use", ORG).assertSuccess();
    exec("context", "project", "use", PROJECT).assertSuccess();

    ProcessResult result = exec("project", "quota", "request-increase", QUOTA_ITEM,
        "--limit", "8", "--justification", JUSTIFICATION);

    result.assertSuccess();
    assertThat(result.stderr()).contains(msg.projectQuotaIncreaseRequestSubmitted());
    assertThat(platform.getRequests()).containsExactly(
        "GET " + QUOTA_PATH, "POST " + QUOTA_PATH + "/increase-request");
  }

  @Test
  void shouldRequireQuotaName() throws Exception {
    ProcessResult result = exec("project", "quota", "request-increase",
        "--org", ORG, "--project", PROJECT, "--limit", "8", "--justification", JUSTIFICATION);

    result.assertExitCode(2);
    assertThat(result.stderr()).contains("Missing required parameter: '<quotaName>'");
    assertThat(platform.getRequests()).isEmpty();
  }

  @Test
  void shouldRequireNewLimit() throws Exception {
    ProcessResult result = exec("project", "quota", "request-increase", QUOTA_ITEM,
        "--org", ORG, "--project", PROJECT, "--justification", JUSTIFICATION);

    result.assertExitCode(2);
    assertThat(result.stderr()).contains("Missing required option: '--limit=<limit>'");
    assertThat(platform.getRequests()).isEmpty();
  }

  @Test
  void shouldRequireJustification() throws Exception {
    ProcessResult result = exec("project", "quota", "request-increase", QUOTA_ITEM,
        "--org", ORG, "--project", PROJECT, "--limit", "8");

    result.assertExitCode(2);
    assertThat(result.stderr())
        .contains("Missing required option: '--justification=<justification>'");
    assertThat(platform.getRequests()).isEmpty();
  }

  @Test
  void shouldRejectIncreaseWhenQuotaItemDoesNotExist() throws Exception {
    ProcessResult result = exec("project", "quota", "request-increase", "unknown-quota",
        "--org", ORG, "--project", PROJECT, "--limit", "8", "--justification", JUSTIFICATION);

    result.assertExitCode(1);
    assertThat(result.stderr()).contains(msg.projectQuotaItemNotFound());
    assertThat(platform.getRequests()).containsExactly("GET " + QUOTA_PATH);
  }

  @ParameterizedTest
  @ValueSource(strings = {"3", "4"})
  void shouldRejectIncreaseWhenNewLimitIsNotHigher(String limit) throws Exception {
    ProcessResult result = exec("project", "quota", "request-increase", QUOTA_ITEM,
        "--org", ORG, "--project", PROJECT, "--limit", limit, "--justification", JUSTIFICATION);

    result.assertExitCode(1);
    assertThat(result.stderr()).contains(msg.projectQuotaNewLimitMustBeHigher());
    assertThat(platform.getRequests()).containsExactly("GET " + QUOTA_PATH);
  }

  private static List<List<String>> quotaRows(ProcessResult result) {
    return result.stdout().lines()
        .skip(1)
        .map(row -> List.of(row.split(" {2,}")))
        .toList();
  }
}
