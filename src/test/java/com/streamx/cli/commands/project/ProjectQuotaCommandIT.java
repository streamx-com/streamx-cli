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
import java.util.Properties;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

@QuarkusTest
class ProjectQuotaCommandIT extends CliBaseIT {

  private static final String ORG = "so-testorg";
  private static final String PROJECT = "so-org-web-a1b2c";
  private static final String QUOTA_PATH =
      "/api/v1/organizations/" + ORG + "/projects/" + PROJECT + "/quota";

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
    ProcessResult result = exec("project", "quota", PROJECT, "--org", ORG);

    result.assertSuccess();
    assertThat(platform.getRequests()).containsExactly("GET " + QUOTA_PATH);
    assertThat(result.stdout()).contains("NAME", "USED", "MAX");
    assertThat(result.stdout()).contains("count/clusteritems.streamx.com", "3", "4");
    assertThat(result.stdout()).contains("count/serviceunititems.streamx.com", "4", "100");
  }

  @Test
  void shouldShowQuotaForCurrentProject() throws Exception {
    exec("context", "org", "use", ORG).assertSuccess();
    exec("context", "project", "use", PROJECT).assertSuccess();

    ProcessResult result = exec("project", "quota");

    result.assertSuccess();
    assertThat(platform.getRequests()).containsExactly("GET " + QUOTA_PATH);
    assertThat(result.stdout()).contains("NAME", "USED", "MAX");
    assertThat(result.stdout()).contains("count/clusteritems.streamx.com", "3", "4");
    assertThat(result.stdout()).contains("count/serviceunititems.streamx.com", "4", "100");
  }

  @Test
  void shouldShowMessageWhenProjectHasNoQuotaItems() throws Exception {
    platform.returnNoQuotaItems();

    ProcessResult result = exec("project", "quota", PROJECT, "--org", ORG);

    result.assertSuccess();
    assertThat(platform.getRequests()).containsExactly("GET " + QUOTA_PATH);
    assertThat(result.stdout().strip()).isEqualTo(msg.projectQuotaItemsListEmpty());
  }

  @Test
  void shouldShowProjectQuotaAsJson() throws Exception {
    ProcessResult result = exec("project", "quota", PROJECT, "--org", ORG, "--output", "json");

    result.assertSuccess();
    ObjectMapper mapper = new ObjectMapper();
    assertThat(mapper.readTree(result.stdout())).isEqualTo(mapper.readTree("""
        [
          {"name":"count/clusteritems.streamx.com","used":"3","max":"4"},
          {"name":"count/serviceunititems.streamx.com","used":"4","max":"100"}
        ]
        """));
  }
}
