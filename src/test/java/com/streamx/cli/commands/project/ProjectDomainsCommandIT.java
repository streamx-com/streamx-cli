package com.streamx.cli.commands.project;

import static com.streamx.cli.commands.project.StubDomainsServer.domain;
import static com.streamx.cli.commands.project.StubDomainsServer.list;
import static com.streamx.cli.i18n.MessageProvider.msg;
import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.streamx.cli.commands.project.domains.DomainsSupport;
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

@QuarkusTest
class ProjectDomainsCommandIT extends CliBaseIT {

  private static final String ORG = "so-testorg";
  private static final String PROJECT = "so-org-web-a1b2c";
  private static final String DOMAINS_PATH =
      "/api/v1/organizations/" + ORG + "/projects/" + PROJECT + "/domains";
  private static final String GET = "GET " + DOMAINS_PATH;
  private static final String SHOP_RECORDS = GET + "/shop.example.com/dns-records";
  private static final String ADD = "POST " + DOMAINS_PATH;
  private static final String DIFF =
      "POST " + DOMAINS_PATH.replace("/domains", "/config/changes/filter");
  private static final String DELETE = "DELETE " + DOMAINS_PATH;
  private static final String CHECKED_AT = "2026-10-29T09:00:00Z";
  private static final String EDGE_HOSTNAME = PROJECT + ".edge-1.example.net";

  private static final String SHOP_PENDING =
      domain("shop.example.com", "PENDING", "OWNERSHIP_RECORD_NOT_MATCHED", "2026-10-29T08:00:00Z");
  private static final String WWW_VERIFIED =
      domain("www.example.com", "VERIFIED", null, "2026-10-28T10:00:00Z");

  private StubDomainsServer platform;

  @BeforeEach
  void setUp() throws IOException {
    platform = new StubDomainsServer();
    platform.applied(SHOP_PENDING, WWW_VERIFIED);

    Properties properties = new Properties();
    properties.setProperty(PlatformConfig.STREAMX_PLATFORM_URL, platform.getUrl());
    Path configFile = getConfigPath();
    Files.createDirectories(configFile.getParent());
    try (OutputStream out = Files.newOutputStream(configFile)) {
      properties.store(out, null);
    }

    setEnv(AccessTokens.STREAMX_PLATFORM_TOKEN, "test-access-token");
    setEnv(DomainsSupport.POLL_INTERVAL_MS, "10");
  }

  @AfterEach
  void tearDown() {
    if (platform != null) {
      platform.close();
    }
    clearEnv(AccessTokens.STREAMX_PLATFORM_TOKEN);
    clearEnv(DomainsSupport.POLL_INTERVAL_MS);
  }

  private ProcessResult domains(String... args) throws Exception {
    return exec(withProject(args));
  }

  private static String[] withProject(String... args) {
    String[] full = new String[args.length + 6];
    full[0] = "project";
    full[1] = "domains";
    System.arraycopy(args, 0, full, 2, args.length);
    full[args.length + 2] = "--org";
    full[args.length + 3] = ORG;
    full[args.length + 4] = "--project";
    full[args.length + 5] = PROJECT;
    return full;
  }

  @Test
  void shouldCompleteDomainIdsAndNamesForExplicitProject() throws Exception {
    ProcessResult result = exec("__complete-domains", ORG, PROJECT);

    result.assertSuccess();
    assertThat(result.stdout().lines().toList())
        .containsExactly("shop", "shop.example.com", "www", "www.example.com");
    assertThat(result.stderr()).isEmpty();
    assertThat(platform.getRequests()).containsExactly(GET);
  }

  @Test
  void shouldExcludeSelectedDomainsByIdOrName() throws Exception {
    ProcessResult result = exec("__complete-domains", ORG, PROJECT, "--exclude=shop");
    result.assertSuccess();
    assertThat(result.stdout().lines().toList()).containsExactly("www", "www.example.com");

    ProcessResult all = exec("__complete-domains", ORG, PROJECT, "--exclude=shop,WWW.example.com");
    all.assertSuccess();
    assertThat(all.stdout()).isBlank();
  }

  @Test
  void shouldCompleteDomainsFromEnvironmentScope() throws Exception {
    setEnv("STREAMX_ORG", ORG);
    setEnv("STREAMX_PROJECT", PROJECT);
    try {
      ProcessResult result = exec("__complete-domains", "", "");

      result.assertSuccess();
      assertThat(result.stdout()).contains("shop.example.com");
      assertThat(platform.getRequests()).containsExactly(GET);
    } finally {
      clearEnv("STREAMX_ORG");
      clearEnv("STREAMX_PROJECT");
    }
  }

  @Test
  void shouldSilentlySkipDomainCompletionWhenPlatformIsUnavailable() throws Exception {
    platform.close();
    platform = null;

    ProcessResult result = exec("__complete-domains", ORG, PROJECT);

    result.assertSuccess();
    assertThat(result.stdout()).isEmpty();
    assertThat(result.stderr()).isEmpty();
  }

  @Test
  void shouldListDomainsWithStatusAndDetails() throws Exception {
    ProcessResult result = domains("list");

    result.assertSuccess();
    assertThat(result.stdout())
        .contains("DOMAIN ID", "DOMAIN NAME", "STATUS", "DETAILS", "NEXT CHECK")
        .containsPattern("shop\\s+shop\\.example\\.com\\s+Checking DNS records\\s+"
            + "Ownership verification record is missing or has the wrong value\\.\\s+"
            + "2026-10-29T08:05:00Z")
        .containsPattern("www\\s+www\\.example\\.com\\s+DNS checks passed\\s+-\\s+-");
    assertThat(platform.getRequests()).containsExactly(GET);
  }

  @Test
  void shouldOmitFractionalSecondsOnlyInTextOutput() throws Exception {
    String timestamp = "2026-10-29T08:05:00.123456Z";
    platform.applied(SHOP_PENDING.replace("2026-10-29T08:05:00Z", timestamp));

    ProcessResult text = domains("list");
    text.assertSuccess();
    assertThat(text.stdout()).contains("2026-10-29T08:05:00Z").doesNotContain(timestamp);

    for (String format : List.of("json", "yaml")) {
      ProcessResult structured = domains("list", "-o", format);
      structured.assertSuccess();
      assertThat(structured.stdout()).contains(timestamp);
    }
  }

  @Test
  void shouldOmitRedundantTimeoutDetails() throws Exception {
    for (String reason : new String[] {"DNS_CHECK_WINDOW_EXPIRED", "VERIFICATION_WINDOW_EXPIRED"}) {
      platform.queueLists(list(domain("shop.example.com", "FAILED", reason,
          "2026-10-29T08:00:00Z")));

      ProcessResult result = domains("list");

      result.assertSuccess();
      assertThat(result.stdout())
          .containsPattern("DNS checks timed out\\s+-\\s+-")
          .doesNotContain(msg.domainReasonDnsCheckWindowExpired());
    }
  }

  @Test
  void shouldListDomainsOnlyWhenQuiet() throws Exception {
    ProcessResult result = domains("list", "-q");

    result.assertSuccess();
    assertThat(result.stdout().strip()).isEqualTo("shop.example.com\nwww.example.com");
  }

  @Test
  void shouldKeepSavedVerificationValuesWithoutDnsRecordsInJson() throws Exception {
    ProcessResult result = domains("list", "-o", "json");

    result.assertSuccess();
    assertThat(result.stdout())
        .contains("\"failureReason\" : \"OWNERSHIP_RECORD_NOT_MATCHED\"")
        .doesNotContain("dnsRecords", "_acme-challenge.shop.example.com");
  }

  @Test
  void shouldSayWhenThereAreNoDomains() throws Exception {
    platform.applied();

    ProcessResult result = domains("list");

    result.assertSuccess();
    assertThat(result.stdout()).contains(msg.domainsListEmpty());
  }

  @Test
  void addReturnsOneObjectWithoutVerificationState() throws Exception {
    ProcessResult result = domains("add", "shop", "shop.example.com", "-o", "json");
    result.assertSuccess();
    JsonNode added = new ObjectMapper().readTree(result.stdout());
    assertThat(added.path("id").asText()).isEqualTo("shop");
    assertThat(added.path("dnsRecords").size()).isEqualTo(2);
    assertThat(added.has("state")).isFalse();
  }

  @Test
  void verifyReturnsRequestedStateWithoutWaiting() throws Exception {
    ProcessResult result = domains("verify", "shop", "-o", "json");
    result.assertSuccess();
    JsonNode checked = new ObjectMapper().readTree(result.stdout());
    assertThat(checked.path("id").asText()).isEqualTo("shop");
    assertThat(checked.path("state").asText()).isEqualTo("PENDING");
  }

  @Test
  void viewerGetsActionableErrorsForDomainChanges() throws Exception {
    platform.denyDomainSetup();
    assertThat(domains("add", "blog", "blog.example.com").stderr())
        .contains(msg.domainEditDenied(PROJECT));
    assertThat(domains("remove", "shop").stderr()).contains(msg.domainEditDenied(PROJECT));
    assertThat(domains("verify", "shop").stderr()).contains(msg.domainVerificationDenied(PROJECT));
  }

  @Test
  void shouldAddOneDomainAndPrintItsRecords() throws Exception {
    ProcessResult result = domains("add", "blog", " Blog.Example.com ");

    result.assertSuccess();
    assertThat(platform.getRequests()).containsExactly(ADD);
    ObjectMapper mapper = new ObjectMapper();
    assertThat(mapper.readTree(platform.getRequestBodies().getFirst()))
        .isEqualTo(mapper.readTree("""
            {"id":"blog","domain":"blog.example.com"}
            """));
    assertThat(result.stdout())
        .startsWith(System.lineSeparator() + "Domain ID   = blog")
        .containsPattern("Domain name\\s+= blog\\.example\\.com")
        .containsSubsequence(msg.domainVerificationAfterApply(), msg.domainDnsSetupInstructions(),
            "Ownership verification record", "  Record type    = TXT",
            "  Name           = _streamx-verification.blog.example.com",
            "  Expected value = streamx-domain-verification=b3Jn",
            "ACME challenge record", "  Record type    = CNAME",
            "  Name           = _acme-challenge.blog.example.com",
            "  Expected value = 0a1b2c3d.acme.example.net", msg.domainCnameInstructions())
        .doesNotContain("shop.example.com");
    assertThat(result.stderr().lines()).containsSequence(
        "This command stages the change without applying it.",
        "See 'streamx project config changes --help' for next steps.");
  }

  @Test
  void shouldAddDomainWithTheGivenId() throws Exception {
    ProcessResult result = domains("add", "news", "blog.example.com");

    result.assertSuccess();
    assertThat(platform.getRequests()).containsExactly(ADD);
    assertThat(result.stderr()).contains(msg.domainAdded("blog.example.com", PROJECT));
  }

  @Test
  void shouldRequireDomainId() throws Exception {
    ProcessResult result = domains("add");

    result.assertExitCode(2);
    assertThat(result.stderr()).contains("Missing required parameter", "<id>");
    assertThat(platform.getRequests()).isEmpty();
  }

  @Test
  void shouldRequireDomain() throws Exception {
    ProcessResult result = domains("add", "blog");

    result.assertExitCode(2);
    assertThat(result.stderr()).contains("Missing required parameter", "<domain>");
    assertThat(platform.getRequests()).isEmpty();
  }

  @Test
  void shouldRefuseSeveralDomains() throws Exception {
    ProcessResult result = domains("add", "news", "blog.example.com", "news.example.com");

    result.assertExitCode(2);
    assertThat(result.stderr()).contains("Unmatched argument", "news.example.com");
    assertThat(platform.getRequests()).isEmpty();
  }

  @Test
  void shouldApplyOnlyTheLastDomainAddedForAnId() throws Exception {
    domains("add", "shop", "blog.example.com").assertSuccess();
    domains("add", "shop", "store.example.com").assertSuccess();
    exec("project", "config", "changes", "apply", "--org", ORG, "--project", PROJECT, "-y")
        .assertSuccess();
    assertThat(domains("list").stdout()).contains("store.example.com")
        .doesNotContain("shop.example.com", "blog.example.com");
  }

  @Test
  void shouldAcceptRepeatedAddition() throws Exception {
    ProcessResult result = domains("add", "shop", "shop.example.com");

    result.assertSuccess();
    assertThat(platform.getRequests()).containsExactly(ADD);
    assertThat(result.stdout()).contains("shop.example.com");
  }

  @Test
  void shouldAllowFixingDuplicateNamesByIdAfterApplyFails() throws Exception {
    domains("add", "blog", "shop.example.com").assertSuccess();
    String[] apply = {"project", "config", "changes", "apply",
        "--org", ORG, "--project", PROJECT, "-y"};
    ProcessResult rejected = exec(apply);
    rejected.assertExitCode(1);
    assertThat(rejected.stderr()).contains("/domains/blog", "Duplicate domain");

    ProcessResult ambiguous = domains("remove", "shop.example.com");
    ambiguous.assertExitCode(1);
    assertThat(ambiguous.stderr())
        .contains(msg.ambiguousDomainRemoval("shop.example.com", "blog, shop"));
    domains("remove", "shop").assertSuccess();
    exec(apply).assertSuccess();
    assertThat(domains("list").stdout()).contains("blog", "shop.example.com");
  }

  @Test
  void shouldNameTheRejectedDomain() throws Exception {
    platform.failAddsWith(400, """
        {"errorCode":400,"errorMessage":"Validation failed","violations":[
          {"field":"domains[blog]","message":"Domain name is too long (at most 231 characters)"}]}
        """);

    ProcessResult result = domains("add", "blog", "blog.example.com");

    result.assertExitCode(1);
    assertThat(result.stderr())
        .contains("Domain 'blog.example.com': Domain name is too long (at most 231 characters)");
  }

  @Test
  void canCompleteAndUndoAnAdditionBeforePublication() throws Exception {
    domains("add", "blog", "blog.example.com").assertSuccess();
    ProcessResult completion = exec("__complete-domains", "--staged", ORG, PROJECT);
    completion.assertSuccess();
    assertThat(completion.stdout()).contains("blog.example.com");
    domains("remove", "blog.example.com").assertSuccess();
    assertThat(platform.getRequests()).containsExactly(ADD, DIFF, DIFF, DELETE + "/blog");
  }

  @Test
  void reviewDiscardAndApplyUseProjectWideStaging() throws Exception {
    domains("add", "news", "news.example.com").assertSuccess();
    ProcessResult review = exec("project", "config", "changes", "show",
        "--org", ORG, "--project", PROJECT, "-o", "json");
    review.assertSuccess();
    assertThat(review.stdout()).contains("news.example.com");
    assertThat(domains("list").stdout()).doesNotContain("news.example.com");

    exec("project", "config", "changes", "discard", "--org", ORG, "--project", PROJECT, "-y")
        .assertSuccess();
    assertThat(exec("__complete-domains", "--staged", ORG, PROJECT).stdout())
        .doesNotContain("news.example.com");
    domains("add", "news", "news.example.com").assertSuccess();
    exec("project", "config", "changes", "apply", "--org", ORG, "--project", PROJECT, "-y")
        .assertSuccess();
    assertThat(domains("list").stdout()).contains("news.example.com");
  }

  @Test
  void shouldRemovePendingDomainWithoutConfirmation() throws Exception {
    ProcessResult result = domains("remove", "shop.example.com");

    result.assertSuccess();
    assertThat(platform.getRequests()).containsExactly(DIFF, DELETE + "/shop");
    assertThat(result.stderr()).contains(msg.domainRemoved("shop.example.com", PROJECT));
  }

  @Test
  void shouldStageVerifiedDomainRemovalWithoutConfirmation() throws Exception {
    ProcessResult result = domains("remove", "www.example.com");

    result.assertSuccess();
    assertThat(platform.getRequests()).containsExactly(DIFF, DELETE + "/www");
    assertThat(result.stderr()).contains(msg.domainRemoved("www.example.com", PROJECT));
  }

  @Test
  void shouldRemoveDomainById() throws Exception {
    ProcessResult result = domains("remove", "shop");

    result.assertSuccess();
    assertThat(platform.getRequests()).containsExactly(DIFF, DELETE + "/shop");
    assertThat(result.stderr()).contains(msg.domainRemoved("shop.example.com", PROJECT));
  }

  @Test
  void shouldReportAbsentDomainOnRemove() throws Exception {
    ProcessResult result = domains("remove", "blog.example.com");

    result.assertSuccess();
    assertThat(result.stderr()).contains(msg.domainNotConfigured("blog.example.com", PROJECT));
    assertThat(platform.getRequests()).containsExactly(DIFF);
  }

  @Test
  void shouldPrintZoneLines() throws Exception {
    ProcessResult result = domains("get-zone-file", "shop.example.com");

    result.assertSuccess();
    assertThat(result.stdout().strip()).isEqualTo(
        "_streamx-verification.shop.example.com. IN TXT \"streamx-domain-verification=b3Jn\"\n"
            + "_acme-challenge.shop.example.com. IN CNAME 0a1b2c3d.acme.example.net.");
    assertThat(platform.getRequests()).containsExactly(GET, SHOP_RECORDS);
  }

  @Test
  void shouldExportZoneByIdWithoutCheckingReadiness() throws Exception {
    ProcessResult result = domains("get-zone-file", "shop");

    result.assertSuccess();
    assertThat(result.stdout()).contains("_streamx-verification.shop.example.com. IN TXT");
    assertThat(platform.getRequests()).containsExactly(GET, SHOP_RECORDS);
    assertThat(result.stderr()).isEmpty();
  }

  @Test
  void shouldExportSelectedDomainsOnceInRequestedOrder() throws Exception {
    platform.applied(SHOP_PENDING, WWW_VERIFIED,
        domain("blog.example.com", "PENDING", null, null));

    ProcessResult result = domains("get-zone-file", "www,SHOP.example.com,www.example.com,shop");

    result.assertSuccess();
    assertThat(result.stdout())
        .containsSubsequence("_streamx-verification.www.example.com.", "_acme-challenge.www.",
            "_streamx-verification.shop.example.com.", "_acme-challenge.shop.")
        .doesNotContain("blog.example.com");
    assertThat(platform.getRequests()).containsExactly(GET,
        GET + "/www.example.com/dns-records", SHOP_RECORDS);
  }

  @Test
  void shouldRejectUnknownDomainBeforeFetchingAnyRecords() throws Exception {
    ProcessResult result = domains("get-zone-file", "shop,unknown,www");

    result.assertExitCode(1);
    assertThat(result.stdout()).isEmpty();
    assertThat(result.stderr()).contains(msg.domainNotConfigured("unknown", PROJECT));
    assertThat(platform.getRequests()).containsExactly(GET);
  }

  @Test
  void shouldExportZoneForAllDomainsByDefault() throws Exception {
    ProcessResult result = domains("get-zone-file");

    result.assertSuccess();
    assertThat(result.stdout()).contains(
        "_streamx-verification.shop.example.com. IN TXT",
        "_acme-challenge.shop.example.com. IN CNAME",
        "_streamx-verification.www.example.com. IN TXT",
        "_acme-challenge.www.example.com. IN CNAME");
    assertThat(platform.getRequests()).containsExactly(GET, SHOP_RECORDS,
        GET + "/www.example.com/dns-records");
    assertThat(result.stderr()).isEmpty();
  }

  @Test
  void shouldNotPrintPartialZoneIfDomainDisappearsDuringExport() throws Exception {
    platform.applied(SHOP_PENDING);
    platform.queueLists(list(SHOP_PENDING, WWW_VERIFIED));

    ProcessResult result = domains("get-zone-file");

    result.assertExitCode(1);
    assertThat(result.stdout()).isEmpty();
    assertThat(result.stderr()).contains(msg.domainNotConfigured("www.example.com", PROJECT));
  }

  @Test
  void shouldRejectZoneWithJsonOutput() throws Exception {
    ProcessResult result = domains("get-zone-file", "shop", "-o", "json");

    result.assertExitCode(2);
    assertThat(platform.getRequests()).isEmpty();
  }

  @Test
  void shouldReturnEmptyZoneForProjectWithoutDomains() throws Exception {
    platform.applied();

    ProcessResult result = domains("get-zone-file");

    result.assertSuccess();
    assertThat(result.stdout()).isEmpty();
    assertThat(result.stderr()).isEmpty();
  }

  @Test
  void viewerCannotExportDnsRecords() throws Exception {
    platform.denyDomainSetup();

    ProcessResult result = domains("get-zone-file");

    result.assertExitCode(1);
    assertThat(result.stderr()).contains(msg.domainSetupRequiresEditor());
    assertThat(result.stdout()).isEmpty();
  }

  @Test
  void viewerCanGetSavedDomainStatus() throws Exception {
    platform.denyDomainSetup();

    ProcessResult result = domains("get", "shop", "-o", "json");

    result.assertSuccess();
    assertThat(result.stdout()).contains("shop.example.com", "PENDING", "lastCheckedAt",
            "nextCheckAt", "attempts", "OWNERSHIP_RECORD_NOT_MATCHED")
        .doesNotContain("\"checkedAt\"", "\"ready\"", "setupComplete")
        .doesNotContain("tlsCertificate", "streamx-domain-verification", "_acme-challenge");
    assertThat(platform.getRequests()).containsExactly(GET);
  }

  @Test
  void viewerCannotWaitForDomainReadiness() throws Exception {
    platform.denyDomainSetup();

    ProcessResult result = domains("get", "shop", "--wait");

    result.assertExitCode(1);
    assertThat(result.stderr()).contains(msg.domainSetupRequiresEditor());
    assertThat(platform.getRequests()).containsExactly(GET);
  }

  @Test
  void shouldRejectZoneWithYamlOutput() throws Exception {
    ProcessResult result = domains("get-zone-file", "--output", "yaml");

    result.assertExitCode(2);
    assertThat(platform.getRequests()).isEmpty();
  }

  @Test
  void shouldNotRequestDnsCheckForPassedDomain() throws Exception {
    ProcessResult result = domains("verify", "www.example.com");

    result.assertSuccess();
    assertThat(platform.getRequests()).containsExactly(GET);
    assertThat(result.stderr())
        .contains(msg.domainDnsChecksAlreadyPassed("www.example.com"));
  }

  @Test
  void shouldWaitForLiveRecordsAndTlsEvenWhenDnsAlreadyPassed() throws Exception {
    platform.queueChecks(
        StubDomainsServer.status("www.example.com", "PASSED", "TLS_CERTIFICATE_CHECK_FAILED",
            "DNS_RECORD_MATCHES", "DNS_RECORD_MATCHES"),
        StubDomainsServer.status("www.example.com", "PASSED", "TLS_CERTIFICATE_READY",
            "DNS_RECORD_MISSING", "DNS_RECORD_MATCHES"),
        StubDomainsServer.status("www.example.com", "PASSED", "TLS_CERTIFICATE_READY",
            "DNS_RECORD_MATCHES", "DNS_RECORD_MATCHES"));

    ProcessResult result = domains("verify", "www", "--wait", "-o", "json");

    result.assertSuccess();
    String status = "GET " + DOMAINS_PATH + "/www.example.com/status";
    assertThat(platform.getRequests()).containsExactly(GET, status, GET, status, GET, status);
    assertThat(result.stderr()).contains(msg.domainTlsCertificateReady("www.example.com"));
    JsonNode statusResult = new ObjectMapper().readTree(result.stdout());
    assertThat(statusResult.path("ready").asBoolean()).isTrue();
    assertThat(statusResult.path("tlsCertificate").asText()).isEqualTo("TLS_CERTIFICATE_READY");
    assertThat(statusResult.path("records").size()).isEqualTo(2);
  }

  @Test
  void shouldTimeOutIfCertificateIsNotReadyAfterDnsVerification() throws Exception {
    clearEnv(DomainsSupport.POLL_INTERVAL_MS);
    platform.queueLists(list(SHOP_PENDING),
        list(domain("shop.example.com", "VERIFIED", null, "2026-10-29T08:01:00Z")));
    platform.queueChecks(StubDomainsServer.status("shop.example.com", "PASSED",
        "TLS_CERTIFICATE_NOT_READY", "DNS_RECORD_MATCHES", "DNS_RECORD_MATCHES"));

    ProcessResult result = domains("verify", "shop", "--wait", "--wait-timeout", "1s",
        "-o", "json");

    result.assertExitCode(1);
    JsonNode status = new ObjectMapper().readTree(result.stdout());
    assertThat(status.path("ready").asBoolean(true)).isFalse();
    assertThat(status.path("dnsChecks").asText()).isEqualTo("PASSED");
    assertThat(status.path("tlsCertificate").asText()).isEqualTo("TLS_CERTIFICATE_NOT_READY");
    assertThat(status.path("records").size()).isEqualTo(2);
    assertThat(result.stderr()).contains("TLS certificate = Not ready",
        msg.domainVerificationWaitTimedOut("shop.example.com", "1s"));
    assertThat(platform.getRequests()).containsExactly(GET,
        "POST " + DOMAINS_PATH + "/shop.example.com/verify", GET,
        "GET " + DOMAINS_PATH + "/shop.example.com/status");
  }

  @Test
  void shouldRejectVerifyWaitWithoutSetupAccess() throws Exception {
    platform.denyDomainSetup();
    ProcessResult result = domains("verify", "www", "--wait");

    result.assertExitCode(1);
    assertThat(result.stderr()).contains(msg.domainSetupRequiresEditor());
    assertThat(platform.getRequests()).containsExactly(GET);
  }

  @Test
  void shouldRequestDnsCheckWithoutWaiting() throws Exception {
    ProcessResult result = domains("verify", "shop.example.com");

    result.assertSuccess();
    assertThat(platform.getRequests())
        .containsExactly(GET, "POST " + DOMAINS_PATH + "/shop.example.com/verify");
    assertThat(result.stderr()).contains(msg.domainVerificationRequested("shop.example.com"));
    assertThat(result.stdout()).contains("Details", "Last checked", "Next check", "Verified at");
  }

  @Test
  void shouldRequestDnsCheckById() throws Exception {
    ProcessResult result = domains("verify", "shop");

    result.assertSuccess();
    assertThat(platform.getRequests())
        .containsExactly(GET, "POST " + DOMAINS_PATH + "/shop.example.com/verify");
    assertThat(result.stderr()).contains(msg.domainVerificationRequested("shop.example.com"));
  }

  @Test
  void shouldIgnoreStaleFailureUntilTheRequestedCheckRuns() throws Exception {
    String failed = domain("shop.example.com", "FAILED", "DNS_CHECK_WINDOW_EXPIRED",
        "2026-10-29T07:00:00Z");
    platform.applied(failed);
    platform.queueLists(
        list(failed),
        list(failed),
        list(domain("shop.example.com", "PENDING", "ACME_DELEGATION_RECORD_MISSING",
            "2026-10-29T08:00:30Z")),
        list(domain("shop.example.com", "VERIFIED", null, "2026-10-29T08:01:00Z")));

    platform.queueChecks(StubDomainsServer.status("shop.example.com", "PASSED",
        "TLS_CERTIFICATE_READY", "DNS_RECORD_MATCHES", "DNS_RECORD_MATCHES"));

    ProcessResult result = domains("verify", "shop.example.com", "--wait");

    result.assertSuccess();
    assertThat(result.stdout()).containsPattern("DNS checks\\s+= DNS checks passed");
    assertThat(result.stderr())
        .contains(msg.domainDnsChecksPendingUntil(
            msg.domainReasonAcmeDelegationRecordMissing(), "2026-10-29T08:05:00Z"))
        .contains(msg.domainDnsChecksPassed("shop.example.com"));
  }

  @Test
  void shouldFailWhenDnsChecksFail() throws Exception {
    platform.queueChecks(StubDomainsServer.status("shop.example.com", "FAILED",
        "DNS_CHECKS_NOT_PASSED", "DNS_RECORD_MISSING", "DNS_RECORD_MATCHES"));
    platform.queueLists(
        list(SHOP_PENDING),
        list(domain("shop.example.com", "PENDING", "OWNERSHIP_RECORD_NOT_MATCHED",
            "2026-10-29T08:00:30Z")),
        list(domain("shop.example.com", "FAILED", "DNS_CHECK_WINDOW_EXPIRED",
            "2026-10-29T09:00:00Z")));

    ProcessResult result = domains("verify", "shop.example.com", "--wait");

    result.assertExitCode(1);
    assertThat(result.stdout()).containsPattern("DNS checks\\s+= DNS checks timed out");
    assertThat(result.stderr()).contains(msg.domainDnsChecksFailed(
        "shop.example.com", msg.domainReasonDnsCheckWindowExpired()));
  }

  @Test
  void shouldIgnoreFailureOfThePreviousWindow() throws Exception {
    // A scheduled check ends the old window between the read and the request.
    platform.queueLists(
        list(SHOP_PENDING),
        list(domain("shop.example.com", "FAILED", "DNS_CHECK_WINDOW_EXPIRED",
            "2026-10-29T08:00:10Z")),
        list(domain("shop.example.com", "PENDING", "OWNERSHIP_RECORD_NOT_MATCHED",
            "2026-10-29T08:00:20Z")),
        list(domain("shop.example.com", "VERIFIED", null, "2026-10-29T08:00:40Z")));

    platform.queueChecks(StubDomainsServer.status("shop.example.com", "PASSED",
        "TLS_CERTIFICATE_READY", "DNS_RECORD_MATCHES", "DNS_RECORD_MATCHES"));

    ProcessResult result = domains("verify", "shop.example.com", "--wait");

    result.assertSuccess();
    assertThat(result.stderr()).contains(msg.domainDnsChecksPassed("shop.example.com"));
  }

  @Test
  void shouldStopWaitingAtTheTimeout() throws Exception {
    platform.queueChecks(StubDomainsServer.status("shop.example.com", "PENDING",
        "DNS_CHECKS_NOT_PASSED", "DNS_RECORD_MISSING", "DNS_RECORD_MATCHES"));
    ProcessResult result = domains("verify", "shop.example.com", "--wait", "--wait-timeout", "1s");

    result.assertExitCode(1);
    assertThat(result.stderr())
        .contains(msg.domainVerificationWaitTimedOut("shop.example.com", "1s"));
  }

  @Test
  void shouldStopWaitingWhenTheDomainIsRemoved() throws Exception {
    platform.queueLists(list(SHOP_PENDING), list(WWW_VERIFIED));

    ProcessResult result = domains("verify", "shop.example.com", "--wait");

    result.assertExitCode(1);
    assertThat(result.stderr())
        .contains(msg.domainRemovedWhileWaiting("shop.example.com", PROJECT));
  }

  @Test
  void shouldRejectInvalidTimeout() throws Exception {
    ProcessResult result = domains(
        "verify", "shop.example.com", "--wait", "--wait-timeout", "PT1H");

    result.assertExitCode(2);
    assertThat(result.stderr()).contains(msg.invalidDuration("PT1H"));
  }

  @Test
  void shouldDescribePollingAndDomainSelection() throws Exception {
    for (String command : new String[] {"get", "verify"}) {
      ProcessResult result = exec("project", "domains", command, "--help");
      result.assertSuccess();
      assertThat(result.stdout()).as(command).containsIgnoringWhitespaces(
          "Check every 5 seconds until DNS checks pass and the TLS certificate is ready");
    }
    ProcessResult zone = exec("project", "domains", "get-zone-file", "--help");
    zone.assertSuccess();
    assertThat(zone.stdout()).contains("Default: all published domains");
    assertThat(exec("project", "domains", "list", "--help").stdout())
        .contains("published custom domains", "config changes show");
    assertThat(exec("project", "domains", "remove", "--help").stdout())
        .contains("Specify a domain ID or name.", "streamx project config changes --help")
        .containsIgnoringWhitespaces(
            "Removing a verified domain stops the project from serving it once the change is"
                + " applied.")
        .doesNotContain("--force");
  }

  @Test
  void shouldGroupWaitOptionsInGetHelp() throws Exception {
    ProcessResult result = exec("project", "domains", "get", "--help");

    result.assertSuccess();
    assertThat(result.stdout())
        .containsSubsequence("--wait ", "--wait-timeout", "--fail-if-not-ready");
  }

  @Test
  void shouldSucceedByDefaultWhenDomainIsNotReady() throws Exception {
    for (String certificate : new String[] {"DNS_CHECKS_NOT_PASSED",
        "TLS_CERTIFICATE_NOT_READY", "TLS_CERTIFICATE_INVALID", "TLS_CERTIFICATE_CHECK_FAILED"}) {
      platform.queueChecks(StubDomainsServer.status("shop.example.com", "PENDING", certificate,
          "DNS_RECORD_MISSING", "DNS_RECORD_VALUE_MISMATCH"));

      ProcessResult result = domains("get", "Shop.Example.com");

      result.assertSuccess();
      assertThat(result.stdout()).contains("Record is missing", "Record mismatch");
      assertThat(result.stderr()).isEmpty();
    }
  }

  @Test
  void shouldRejectGetOfUnknownDomainIdEvenWithFailureFlag() throws Exception {
    ProcessResult result = domains("get", "unknown-id", "--fail-if-not-ready");

    result.assertExitCode(1);
    assertThat(result.stderr()).contains(msg.domainNotConfigured("unknown-id", PROJECT));
    assertThat(platform.getRequests()).containsExactly(GET);
  }

  @Test
  void shouldRejectRemovedStatusCommand() throws Exception {
    ProcessResult result = domains("status", "shop.example.com");

    result.assertExitCode(2);
  }

  @Test
  void shouldShowWhichRecordsAreMissing() throws Exception {
    platform.queueChecks(StubDomainsServer.status("shop.example.com", "PENDING",
        "DNS_CHECKS_NOT_PASSED",
        "DNS_RECORD_MISSING", "DNS_RECORD_VALUE_MISMATCH"));

    ProcessResult result = domains("get", "shop.example.com", "--fail-if-not-ready");

    result.assertExitCode(1);
    assertThat(result.stdout()).isEqualToNormalizingNewlines("""
        Domain ID       = shop
        Domain name     = shop.example.com
        DNS checks      = Checking DNS records
        Details         = Ownership verification record is missing or has the wrong value.
        Attempts        = 2
        Last checked    = 2026-10-29T08:00:00Z
        Next check      = 2026-10-29T08:05:00Z
        Verified at     = -
        TLS certificate = DNS checks have not passed
        Live check at   = 2026-10-29T09:00:00Z

        Add both records at your DNS provider.
        If your provider automatically appends the zone name, omit it from the record name.

        Ownership verification record
          Status         = Record is missing
          Record type    = TXT
          Name           = _streamx-verification.shop.example.com
          Expected value = streamx-domain-verification=b3Jn

        ACME challenge record
          Status         = Record mismatch
          Record type    = CNAME
          Name           = _acme-challenge.shop.example.com
          Expected value = 0a1b2c3d.acme.example.net
          Found value    = old.acme.example.org

        Keep the CNAME record while using this domain with StreamX.
        If you use Cloudflare, set its proxy status to DNS only.
        """);
    assertThat(result.stderr()).contains(msg.domainDnsChecksNotPassed("shop.example.com"));
  }

  @Test
  void shouldKeepLongDnsValuesIntactInSeparateRecordSections() throws Exception {
    String target = "a".repeat(63) + ".acme.sandbox.example.net";
    String txt = "streamx-domain-verification=" + "b".repeat(120);
    platform.queueChecks(StubDomainsServer.status("shop.example.com", "PENDING",
        "DNS_CHECKS_NOT_PASSED", "DNS_RECORD_MISSING", "DNS_RECORD_VALUE_MISMATCH")
        .replace("0a1b2c3d.acme.example.net", target)
        .replace("streamx-domain-verification=b3Jn", txt));

    ProcessResult result = domains("get", "shop.example.com", "--fail-if-not-ready");

    result.assertExitCode(1);
    assertThat(result.stdout().lines().toList())
        .contains("  Expected value = " + target, "  Expected value = " + txt,
            "  Found value    = old.acme.example.org");
    assertThat(result.stdout()).doesNotContain("REQUIRED VALUE", "Expected:");
  }

  @Test
  void shouldIgnoreStatusFieldsItDoesNotKnow() throws Exception {
    String status = StubDomainsServer.status("shop.example.com", "PASSED", "TLS_CERTIFICATE_READY",
        "DNS_RECORD_MATCHES", "DNS_RECORD_MATCHES");
    platform.queueChecks(status.substring(0, status.lastIndexOf('}'))
        + ",\"gateways\":[{\"hostname\":\"" + EDGE_HOSTNAME + "\",\"status\":\"SERVED\"}]}");

    ProcessResult result = domains("get", "shop.example.com");

    result.assertSuccess();
    assertThat(result.stdout()).doesNotContain(EDGE_HOSTNAME);
    assertThat(result.stderr())
        .contains(msg.domainTlsCertificateReady("shop.example.com"))
        .doesNotContain("dashboard", "gateway");
  }

  @Test
  void shouldReportMissingRouteWithoutSetupInstructions() throws Exception {
    platform.queueChecks(StubDomainsServer.status("shop.example.com", "PASSED",
        "DOMAIN_NOT_IN_MESH_ROUTES",
        "DNS_RECORD_MATCHES", "DNS_RECORD_MATCHES"));

    ProcessResult result = domains("get", "shop.example.com", "--fail-if-not-ready");

    result.assertExitCode(1);
    assertThat(result.stdout())
        .doesNotContain(msg.domainDnsSetupInstructions(), msg.domainCnameInstructions());
    assertThat(result.stderr())
        .contains(msg.domainNotInMeshRoutes("shop.example.com"))
        .doesNotContain("mesh/mesh.yaml", "deploy", "gateway");
  }

  @Test
  void shouldExplainHowToRetryFailedDnsChecks() throws Exception {
    platform.queueChecks(StubDomainsServer.status("shop.example.com", "FAILED",
        "DNS_CHECKS_NOT_PASSED",
        "DNS_RECORD_MATCHES", "DNS_RECORD_MATCHES"));

    ProcessResult result = domains("get", "shop.example.com", "--fail-if-not-ready");

    result.assertExitCode(1);
    assertThat(result.stderr())
        .contains(msg.domainDnsChecksRetry("shop.example.com"))
        .doesNotContain(msg.domainDnsChecksNotPassed("shop.example.com"));
  }

  @Test
  void shouldDescribeDnsChecksWithoutAFailureReason() throws Exception {
    platform.queueLists(
        list(SHOP_PENDING),
        list(domain("shop.example.com", "PENDING", null, "2026-10-29T08:00:30Z")),
        list(domain("shop.example.com", "VERIFIED", null, "2026-10-29T08:01:00Z")));

    platform.queueChecks(StubDomainsServer.status("shop.example.com", "PASSED",
        "TLS_CERTIFICATE_READY", "DNS_RECORD_MATCHES", "DNS_RECORD_MATCHES"));

    ProcessResult result = domains("verify", "shop.example.com", "--wait");

    result.assertSuccess();
    assertThat(result.stderr())
        .contains(msg.domainCheckingDnsUntil("shop.example.com", "2026-10-29T08:05:00Z"))
        .doesNotContain("DNS checks pending: Pending")
        .doesNotContain(msg.domainNotInMeshRoutes("shop.example.com"));
  }

  @Test
  void shouldExplainRecordProblemsEvenWhenTheCertificateIsReady() throws Exception {
    platform.queueChecks(StubDomainsServer.status("shop.example.com", "PASSED",
        "TLS_CERTIFICATE_READY", "DNS_RECORD_MISSING", "DNS_RECORD_VALUE_MISMATCH"));

    ProcessResult result = domains("get", "shop", "--fail-if-not-ready", "-o", "json");

    result.assertExitCode(1);
    assertThat(result.stdout()).contains("\"ready\" : false").doesNotContain("setupComplete");
    assertThat(result.stderr())
        .contains("Ownership verification record (_streamx-verification.shop.example.com): "
            + "Record is missing", "ACME challenge record (_acme-challenge.shop.example.com): "
            + "Record mismatch")
        .doesNotContain(msg.domainTlsCertificateCheckFailed("shop.example.com"));
  }

  @Test
  void shouldRequireBothExpectedDnsChecksForReadiness() throws Exception {
    String ready = StubDomainsServer.status("www.example.com", "PASSED",
        "TLS_CERTIFICATE_READY", "DNS_RECORD_MATCHES", "DNS_RECORD_MATCHES");
    ObjectMapper mapper = new ObjectMapper();
    ObjectNode empty = mapper.readValue(ready, ObjectNode.class);
    empty.withArray("records").removeAll();
    ObjectNode partial = mapper.readValue(ready, ObjectNode.class);
    partial.withArray("records").remove(0);
    platform.queueChecks(empty.toString(), partial.toString(),
        ready.replace("ACME_DELEGATION", "OWNERSHIP_VERIFICATION"),
        ready.replace("CNAME", "TXT"));

    for (int i = 0; i < 4; i++) {
      ProcessResult result = domains("get", "www", "--fail-if-not-ready", "-o", "json");
      result.assertExitCode(1);
      assertThat(mapper.readTree(result.stdout()).path("ready").asBoolean(true)).isFalse();
      assertThat(result.stderr()).contains(msg.domainIncompleteDnsStatus("www.example.com"));
    }
  }

  @Test
  void shouldReportReadinessInYaml() throws Exception {
    platform.queueChecks(StubDomainsServer.status("shop.example.com", "PASSED",
        "TLS_CERTIFICATE_READY", "DNS_RECORD_MATCHES", "DNS_RECORD_MATCHES"));

    ProcessResult result = domains("get", "shop", "-o", "yaml");

    result.assertSuccess();
    assertThat(result.stdout()).contains("ready: true").doesNotContain("setupComplete");
  }

  @Test
  void shouldSucceedWhenTheDomainIsReady() throws Exception {
    platform.queueChecks(StubDomainsServer.status("shop.example.com", "PASSED",
        "TLS_CERTIFICATE_READY",
        "DNS_RECORD_MATCHES", "DNS_RECORD_MATCHES"));

    ProcessResult result = domains("get", "shop.example.com", "--fail-if-not-ready");

    result.assertSuccess();
    assertThat(result.stderr())
        .contains(msg.domainTlsCertificateReady("shop.example.com"))
        .doesNotContain("dashboard", "gateway");
    assertThat(platform.getRequests())
        .containsExactly(GET, "GET " + DOMAINS_PATH + "/shop.example.com/status");
  }

  @Test
  void shouldGetSetupById() throws Exception {
    platform.queueChecks(StubDomainsServer.status("shop.example.com", "PASSED",
        "TLS_CERTIFICATE_READY",
        "DNS_RECORD_MATCHES", "DNS_RECORD_MATCHES"));

    ProcessResult result = domains("get", "shop");

    result.assertSuccess();
    assertThat(result.stdout())
        .contains("Domain ID       = shop", "Domain name     = shop.example.com");
    assertThat(platform.getRequests())
        .containsExactly(GET, "GET " + DOMAINS_PATH + "/shop.example.com/status");
    assertThat(result.stderr())
        .contains(msg.domainTlsCertificateReady("shop.example.com"))
        .doesNotContain("dashboard", "gateway");
  }

  @Test
  void shouldWaitUntilTheDomainIsReady() throws Exception {
    platform.queueChecks(
        StubDomainsServer.status("shop.example.com", "PENDING", "DNS_CHECKS_NOT_PASSED",
            "DNS_RECORD_MISSING", "DNS_RECORD_MISSING"),
        StubDomainsServer.status("shop.example.com", "PASSED", "TLS_CERTIFICATE_NOT_READY",
            "DNS_RECORD_MATCHES", "DNS_RECORD_MATCHES"),
        StubDomainsServer.status("shop.example.com", "PASSED", "TLS_CERTIFICATE_READY",
            "DNS_RECORD_MATCHES", "DNS_RECORD_MATCHES"));

    ProcessResult result = domains("get", "shop.example.com", "--wait");

    result.assertSuccess();
    // Earlier rounds are progress on stderr; stdout holds the final result only.
    assertThat(result.stdout())
        .contains("Domain ID       = shop", "Domain name     = shop.example.com")
        .contains("TLS certificate = Ready")
        .doesNotContain("Not ready", "Checking DNS records");
    assertThat(result.stderr())
        .contains("Domain ID       = shop", "Domain name     = shop.example.com")
        .contains("DNS checks      = Checking DNS records")
        .doesNotContain(msg.domainDnsSetupInstructions(), msg.domainCnameInstructions())
        .contains("TLS certificate = DNS checks have not passed")
        .contains("TLS certificate = Not ready")
        .contains(msg.domainTlsCertificateReady("shop.example.com"));
  }

  @Test
  void shouldReturnLastStatusWhenGetTimesOut() throws Exception {
    clearEnv(DomainsSupport.POLL_INTERVAL_MS);
    platform.queueChecks(StubDomainsServer.status("shop.example.com", "PASSED",
        "TLS_CERTIFICATE_NOT_READY", "DNS_RECORD_MATCHES", "DNS_RECORD_MATCHES"));

    ProcessResult result = domains("get", "shop", "--wait", "--wait-timeout", "1s", "-o", "json");

    result.assertExitCode(1);
    assertThat(result.stderr())
        .contains(msg.domainVerificationWaitTimedOut("shop.example.com", "1s"));
    assertThat(new ObjectMapper().readTree(result.stdout()).path("tlsCertificate").asText())
        .isEqualTo("TLS_CERTIFICATE_NOT_READY");
    assertThat(platform.getRequests()).filteredOn(path -> path.endsWith("/status")).hasSize(1);
  }

  @Test
  void shouldRejectInvalidGetWaitTimeout() throws Exception {
    domains("get", "shop", "--wait", "--wait-timeout", "0s").assertExitCode(2);
    assertThat(platform.getRequests()).isEmpty();
  }

  @Test
  void shouldRejectGetOfUnknownDomain() throws Exception {
    ProcessResult result = domains("get", "blog.example.com");

    result.assertExitCode(1);
    assertThat(result.stderr()).contains(msg.domainNotConfigured("blog.example.com", PROJECT));
  }

  @Test
  void shouldKeepRawStatusValuesInJson() throws Exception {
    platform.queueChecks(StubDomainsServer.status("shop.example.com", "PASSED",
        "TLS_CERTIFICATE_INVALID", "DNS_RECORD_MATCHES", "DNS_LOOKUP_FAILED"));

    ProcessResult result = domains("get", "shop.example.com",
        "--fail-if-not-ready", "-o", "json");

    result.assertExitCode(1);
    assertThat(result.stdout())
        .contains("\"id\" : \"shop\"", "\"domain\" : \"shop.example.com\"")
        .contains("\"tlsCertificate\" : \"TLS_CERTIFICATE_INVALID\"")
        .contains("\"purpose\" : \"ACME_DELEGATION\"")
        .contains("\"status\" : \"DNS_LOOKUP_FAILED\"");
    assertThat(result.stderr())
        .contains(msg.domainTlsCertificateInvalid("shop.example.com"));
  }


  @Test
  void shouldExplainNotFound() throws Exception {
    platform.failWith(404, "");

    ProcessResult result = domains("list");

    result.assertExitCode(1);
    assertThat(result.stderr()).contains(msg.domainsNotFound(PROJECT));
  }

  @Test
  void shouldExplainUnsupportedPlatform() throws Exception {
    platform.failWith(501, "{\"errorCode\":501,\"errorMessage\":\"Not implemented\"}");

    ProcessResult result = domains("list");

    result.assertExitCode(1);
    assertThat(result.stderr()).contains(msg.domainsNotSupported());
  }

  @Test
  void shouldPassConflictsThrough() throws Exception {
    platform.failWith(409, """
        {"errorCode":409,
         "errorMessage":"Failed to update cloud config. Too many concurrent updates"}
        """);

    ProcessResult result = domains("list");

    result.assertExitCode(1);
    assertThat(result.stderr()).contains("Too many concurrent updates");
  }
}
