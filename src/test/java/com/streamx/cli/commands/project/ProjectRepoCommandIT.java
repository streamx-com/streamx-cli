package com.streamx.cli.commands.project;

import static com.streamx.cli.i18n.MessageProvider.msg;
import static org.assertj.core.api.Assertions.assertThat;

import com.streamx.cli.platform.AccessTokens;
import com.streamx.cli.platform.PlatformConfig;
import com.streamx.cli.test.CliBaseIT;
import io.quarkus.test.junit.QuarkusTest;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Instant;
import java.util.Base64;
import java.util.Properties;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

@QuarkusTest
class ProjectRepoCommandIT extends CliBaseIT {

  private static final String ORG = "so-testorg";
  private static final String PROJECT = "so-org-web-a1b2c";
  private static final String REPO_PATH =
      "/api/v1/organizations/" + ORG + "/projects/" + PROJECT + "/repository";

  private static final String FIRST_COMMIT_ID = "abcdef0123456789abcdef0123456789abcdef01";
  private static final String SECOND_COMMIT_ID = "1234567890abcdef1234567890abcdef12345678";
  private static final String THIRD_COMMIT_ID = "fedcba9876543210fedcba9876543210fedcba98";
  private static final String COMMITS = """
      [
        {"commitId":"%s","authorEmail":"dev@example.com","message":"Fix build",
         "committedAt":"2026-01-02T12:34:56.789+02:00"},
        {"commitId":"%s","authorEmail":"ops@example.com","message":"Deploy",
         "committedAt":"2026-01-01T10:00:00Z"}
      ]
      """.formatted(FIRST_COMMIT_ID, SECOND_COMMIT_ID);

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

  private ProcessResult repo(String... args) throws Exception {
    String[] base = {"project", "repo"};
    String[] full = new String[base.length + args.length + 4];
    System.arraycopy(base, 0, full, 0, base.length);
    System.arraycopy(args, 0, full, base.length, args.length);
    full[base.length + args.length] = "--org";
    full[base.length + args.length + 1] = ORG;
    full[base.length + args.length + 2] = "--project";
    full[base.length + args.length + 3] = PROJECT;
    return exec(full);
  }

  @Test
  void setConnectsWhenNoRepositoryYet() throws Exception {
    platform.returnNoRepository();

    ProcessResult result = repo("set", "--uri", "git@github.com:acme/web.git",
        "--branch", "main");

    result.assertSuccess();
    assertThat(platform.getRequests())
        .containsExactly("GET " + REPO_PATH, "POST " + REPO_PATH);
    assertThat(platform.getRequestBodies().get(1))
        .contains("\"uri\":\"git@github.com:acme/web.git\"")
        .contains("\"branch\":\"main\"");
    assertThat(result.stderr()).contains(msg.projectRepoConnected(PROJECT));
  }

  @Test
  void setUpdatesWhenRepositoryExists() throws Exception {
    ProcessResult result = repo("set", "--uri", "git@github.com:acme/web.git",
        "--branch", "develop");

    result.assertSuccess();
    assertThat(platform.getRequests())
        .containsExactly("GET " + REPO_PATH, "PATCH " + REPO_PATH);
    assertThat(result.stderr()).contains(msg.projectRepoUpdated(PROJECT));
  }

  @Test
  void getShowsRepositoryDetails() throws Exception {
    ProcessResult result = repo("get");

    result.assertSuccess();
    assertThat(result.stdout())
        .contains("uri     = git@github.com:acme/web.git")
        .contains("branch  = main")
        .contains("commit  = abc1234")
        .contains("ready   = true");
  }

  @Test
  void getFailsCleanlyWithoutRepository() throws Exception {
    platform.returnNoRepository();

    ProcessResult result = repo("get");

    result.assertExitCode(1);
    assertThat(result.stderr()).contains("has no repository connected");
  }

  @Test
  void commitsShowsShortenedCommitIdsAndTimestampsWithoutFractions() throws Exception {
    platform.returnCommits(COMMITS);

    ProcessResult result = repo("commits");

    result.assertSuccess();
    assertThat(platform.getRequests()).containsExactly("GET " + REPO_PATH + "/commits");
    assertThat(result.stdout()).isEqualToNormalizingWhitespace("""
        COMMIT ID  AUTHOR           MESSAGE    COMMITTED AT
        abcdef0    dev@example.com  Fix build  2026-01-02T12:34:56+02:00
        1234567    ops@example.com  Deploy     2026-01-01T10:00:00Z
        """);
  }

  @Test
  void quietCommitsPrintsFullIdsInRepositoryOrder() throws Exception {
    platform.returnCommits(COMMITS);

    ProcessResult result = repo("commits", "-q");

    result.assertSuccess();
    assertThat(result.stdout().lines()).containsExactly(FIRST_COMMIT_ID, SECOND_COMMIT_ID);
  }

  @Test
  void commitsLimitReturnsOnlyTheFirstCommit() throws Exception {
    platform.returnCommits(COMMITS);

    ProcessResult result = repo("commits", "--limit", "1", "--quiet");

    result.assertSuccess();
    assertThat(result.stdout().lines()).containsExactly(FIRST_COMMIT_ID);
  }

  private void returnOneOldAndTwoRecentCommits() {
    Instant now = Instant.now();
    platform.returnCommits("""
        [
          {"commitId":"%s","committedAt":"%s"},
          {"commitId":"%s","committedAt":"%s"},
          {"commitId":"%s","committedAt":"%s"}
        ]
        """.formatted(FIRST_COMMIT_ID, now.minusSeconds(7200),
        SECOND_COMMIT_ID, now.minusSeconds(600), THIRD_COMMIT_ID, now));
  }

  @Test
  void commitsSinceReturnsAllCommitsWithinTheDuration() throws Exception {
    returnOneOldAndTwoRecentCommits();

    ProcessResult result = repo("commits", "--since", "1h", "--quiet");

    result.assertSuccess();
    assertThat(result.stdout().lines()).containsExactly(SECOND_COMMIT_ID, THIRD_COMMIT_ID);
  }

  @Test
  void commitsFiltersByAgeBeforeApplyingLimit() throws Exception {
    returnOneOldAndTwoRecentCommits();

    ProcessResult result = repo("commits", "--since", "1h", "--limit", "1", "--quiet");

    result.assertSuccess();
    assertThat(result.stdout().lines()).containsExactly(SECOND_COMMIT_ID);
  }

  @Test
  void commitsReportsEmptyHistoryUnlessQuiet() throws Exception {
    platform.returnCommits("[]");

    ProcessResult result = repo("commits");
    result.assertSuccess();
    assertThat(result.stdout().strip()).isEqualTo(msg.projectCommitsListEmpty());

    ProcessResult quiet = repo("commits", "--quiet");
    quiet.assertSuccess();
    assertThat(quiet.stdout()).isBlank();
  }

  @Test
  void commitsRejectsInvalidDurationBeforeCallingPlatform() throws Exception {
    ProcessResult result = repo("commits", "--since", "1w");

    result.assertExitCode(2);
    assertThat(result.stderr()).contains(msg.invalidDuration("1w"));
    assertThat(platform.getRequests()).isEmpty();
  }

  @Test
  void removeDisconnectsRepository() throws Exception {
    ProcessResult result = repo("remove");

    result.assertSuccess();
    assertThat(platform.getRequests()).containsExactly("DELETE " + REPO_PATH);
    assertThat(result.stderr()).contains(msg.projectRepoRemoved(PROJECT));
  }

  @Test
  void sshKeySetCreatesWhenAbsent() throws Exception {
    Path keyFile = streamxHome.resolve("deploy-key");
    Files.writeString(keyFile, "KEY BYTES");
    String expected = Base64.getEncoder()
        .encodeToString("KEY BYTES".getBytes(StandardCharsets.UTF_8));

    ProcessResult result = repo("ssh-key", "set", keyFile.toString());

    result.assertSuccess();
    assertThat(platform.getRequests()).containsExactly(
        "GET " + REPO_PATH + "/ssh-key/exists",
        "POST " + REPO_PATH + "/ssh-key");
    assertThat(platform.getRequestBodies().get(1))
        .contains("\"privateKeyBase64\":\"" + expected + "\"");
    assertThat(result.stderr()).contains(msg.projectSshKeySet(PROJECT));
  }

  @Test
  void sshKeySetReplacesWhenPresent() throws Exception {
    platform.sshKeyExists(true);
    Path keyFile = streamxHome.resolve("deploy-key");
    Files.writeString(keyFile, "KEY BYTES");

    ProcessResult result = repo("ssh-key", "set", keyFile.toString());

    result.assertSuccess();
    assertThat(platform.getRequests()).containsExactly(
        "GET " + REPO_PATH + "/ssh-key/exists",
        "PATCH " + REPO_PATH + "/ssh-key");
  }

  @Test
  void sshKeyShowPrintsPublicKey() throws Exception {
    platform.sshKeyExists(true);

    ProcessResult result = repo("ssh-key", "show");

    result.assertSuccess();
    assertThat(result.stdout()).contains("ssh-ed25519 STORED-PUBLIC");
  }

  @Test
  void sshKeyShowFailsCleanlyWithoutKey() throws Exception {
    ProcessResult result = repo("ssh-key", "show");

    result.assertExitCode(1);
    assertThat(result.stderr()).contains("has no SSH key configured");
  }

  @Test
  void sshKeyRemoveDeletesKey() throws Exception {
    platform.sshKeyExists(true);

    ProcessResult result = repo("ssh-key", "remove");

    result.assertSuccess();
    assertThat(platform.getRequests()).containsExactly("DELETE " + REPO_PATH + "/ssh-key");
    assertThat(result.stderr()).contains(msg.projectSshKeyRemoved(PROJECT));
  }

  @Test
  void sshKeyGenerateWritesKeyPairFilesWithoutPrintingKeys() throws Exception {
    Path keyFile = streamxHome.resolve("generated-key");

    ProcessResult result = exec(
        "project", "repo", "ssh-key", "generate", keyFile.toString(), "--org", ORG);

    result.assertSuccess();
    assertThat(platform.getRequests()).containsExactly(
        "POST /api/v1/organizations/" + ORG + "/projects/repository/ssh-key/generate-key-pair");
    Path publicKeyFile = streamxHome.resolve("generated-key.pub");
    assertThat(keyFile).content().isEqualTo("GENERATED-PRIVATE\n");
    assertThat(publicKeyFile).content().isEqualTo("ssh-ed25519 GENERATED-PUBLIC\n");
    assertThat(Files.getPosixFilePermissions(keyFile))
        .isEqualTo(PosixFilePermissions.fromString("rw-------"));
    assertThat(result.stderr())
        .contains(msg.projectSshKeyPairWritten(keyFile.toString(), publicKeyFile.toString()));
    assertThat(result.stdout()).doesNotContain("GENERATED-PRIVATE");
  }

  @Test
  void sshKeyGenerateRefusesToOverwriteExistingFile() throws Exception {
    Path keyFile = streamxHome.resolve("existing-key");
    Files.writeString(keyFile, "old");

    ProcessResult result = exec(
        "project", "repo", "ssh-key", "generate", keyFile.toString(), "--org", ORG);

    result.assertExitCode(1);
    assertThat(result.stderr()).contains(msg.projectSshKeyFileExists(keyFile.toString()));
    assertThat(platform.getRequests()).isEmpty();
    assertThat(keyFile).content().isEqualTo("old");
  }
}
