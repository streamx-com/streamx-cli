package com.streamx.cli.commands.project.domains;

import static com.streamx.cli.i18n.MessageProvider.msg;

import com.streamx.cli.framework.CliException;
import com.streamx.cli.framework.DetailsView;
import com.streamx.cli.framework.TextList;
import com.streamx.cli.platform.DnsRecordCheckView;
import com.streamx.cli.platform.DnsRecordView;
import com.streamx.cli.platform.DomainStatusView;
import com.streamx.cli.platform.DomainView;
import com.streamx.cli.platform.ProjectDomainView;
import com.streamx.cli.platform.generated.model.DomainStatus.DnsChecksEnum;
import com.streamx.cli.platform.generated.model.DomainStatus.TlsCertificateEnum;
import com.streamx.cli.platform.generated.model.DomainStatusRecordsInner.StatusEnum;
import com.streamx.cli.platform.generated.model.ProjectDomainDnsRecordsDnsRecordsInner.TypeEnum;
import com.streamx.cli.platform.generated.model.VerifyDomain200Response.StateEnum;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

public final class DomainsSupport {

  // Shorter waits for tests.
  public static final String POLL_INTERVAL_MS = "STREAMX_DOMAINS_POLL_INTERVAL_MS";

  private DomainsSupport() {
  }

  public static String normalizeDomain(String domain) {
    return domain.trim().toLowerCase(Locale.ROOT);
  }

  public static Map<String, String> parseDomains(List<String> entries) {
    Map<String, String> domains = new LinkedHashMap<>();
    for (String entry : entries) {
      String[] parts = entry.split("=", -1);
      if (parts.length != 2 || parts[0].isBlank() || parts[1].isBlank()) {
        throw new CliException(msg.invalidDomainEntry(entry));
      }
      String id = parts[0].trim();
      if (domains.putIfAbsent(id, normalizeDomain(parts[1])) != null) {
        throw new CliException(msg.duplicateDomainId(id));
      }
    }
    return domains;
  }

  /** Finds a domain by its normalized ID or domain name. */
  public static Optional<ProjectDomainView> findDomain(List<ProjectDomainView> domains,
      String domain) {
    return domains.stream()
        .filter(candidate -> domain.equals(candidate.id()) || domain.equals(candidate.domain()))
        .findFirst();
  }

  public static ProjectDomainView getByDomainName(List<ProjectDomainView> domains, String domain,
                                                  String projectId) {
    return findDomain(domains, domain)
        .orElseThrow(() -> new CliException(msg.domainNotConfigured(domain, projectId)));
  }

  public static Duration resolvePollInterval() {
    String interval = System.getenv(POLL_INTERVAL_MS);
    if (interval == null || interval.isBlank()) {
      interval = System.getProperty(POLL_INTERVAL_MS);
    }
    return interval == null || interval.isBlank()
        ? Duration.ofSeconds(5) : Duration.ofMillis(Long.parseLong(interval.trim()));
  }

  public static boolean waitForNextPoll(Duration interval, Instant deadline) {
    Duration remaining = Duration.between(Instant.now(), deadline);
    if (!remaining.isPositive()) {
      return false;
    }
    try {
      Thread.sleep(remaining.compareTo(interval) < 0 ? remaining : interval);
      return Instant.now().isBefore(deadline);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new CliException(msg.domainsWaitInterrupted(), e);
    }
  }

  public static String describeDnsCheckReason(String reason) {
    if (reason == null) {
      return null;
    }
    return switch (reason) {
      case "OWNERSHIP_RECORD_NOT_MATCHED", "TXT_RECORD_NOT_FOUND" ->
          msg.domainReasonOwnershipRecordNotMatched();
      case "ACME_DELEGATION_RECORD_MISSING", "CNAME_RECORD_NOT_FOUND" ->
          msg.domainReasonAcmeDelegationRecordMissing();
      case "ACME_DELEGATION_RECORD_MISMATCH", "CNAME_TARGET_MISMATCH" ->
          msg.domainReasonAcmeDelegationRecordMismatch();
      case "DNS_LOOKUP_FAILED" -> msg.domainReasonDnsLookupFailed();
      case "DNS_CHECK_WINDOW_EXPIRED", "VERIFICATION_WINDOW_EXPIRED" ->
          msg.domainReasonDnsCheckWindowExpired();
      case "ORGANIZATION_NOT_RESOLVED" -> msg.domainReasonOrganizationNotResolved();
      default -> reason;
    };
  }

  /** Readable labels for text output; enum values remain unchanged in JSON and YAML. */
  public static String describeVerificationState(StateEnum state) {
    if (state == null) {
      return msg.domainStatusUnknown();
    }
    return switch (state) {
      case PENDING -> msg.domainStatusCheckingDns();
      case VERIFIED -> msg.domainStatusDnsChecksPassed();
      case FAILED -> msg.domainStatusDnsChecksFailed();
    };
  }

  public static String describeDnsChecks(DnsChecksEnum state) {
    if (state == null) {
      return msg.domainStatusUnknown();
    }
    return switch (state) {
      case PENDING -> msg.domainStatusCheckingDns();
      case PASSED -> msg.domainStatusDnsChecksPassed();
      case FAILED -> msg.domainStatusDnsChecksFailed();
    };
  }

  public static String describeTlsCertificate(TlsCertificateEnum status) {
    if (status == null) {
      return msg.domainStatusUnknown();
    }
    return switch (status) {
      case DNS_CHECKS_NOT_PASSED -> msg.domainStatusDnsChecksNotPassed();
      case DOMAIN_NOT_IN_MESH_ROUTES -> msg.domainStatusNotInMeshRoutes();
      case ACME_DELEGATION_RECORD_INVALID -> msg.domainStatusAcmeDelegationRecordInvalid();
      case TLS_CERTIFICATE_INVALID -> msg.domainStatusTlsCertificateInvalid();
      case TLS_CERTIFICATE_NOT_READY -> msg.domainStatusTlsCertificateNotReady();
      case TLS_CERTIFICATE_READY -> msg.domainStatusTlsCertificateReady();
      case TLS_CERTIFICATE_CHECK_FAILED -> msg.domainStatusTlsCertificateCheckFailed();
    };
  }

  public static String describeDnsRecord(StatusEnum status) {
    if (status == null) {
      return msg.domainStatusUnknown();
    }
    return switch (status) {
      case DNS_RECORD_MATCHES -> msg.domainRecordStatusInPlace();
      case DNS_RECORD_MISSING -> msg.domainRecordStatusMissing();
      case DNS_RECORD_VALUE_MISMATCH -> msg.domainRecordStatusMismatch();
      case DNS_LOOKUP_FAILED -> msg.domainRecordStatusLookupFailed();
    };
  }

  public static boolean dnsChecksTimedOut(ProjectDomainView domain) {
    return domain.failed() && isTimeoutReason(domain.failureReason());
  }

  private static boolean isTimeoutReason(String reason) {
    return "DNS_CHECK_WINDOW_EXPIRED".equals(reason)
        || "VERIFICATION_WINDOW_EXPIRED".equals(reason);
  }

  public static String describeDnsCheckState(ProjectDomainView domain) {
    if (dnsChecksTimedOut(domain)) {
      return msg.domainStatusDnsChecksTimedOut();
    }
    return describeVerificationState(domain.state());
  }

  public static String formatTimestamp(String timestamp) {
    if (timestamp == null) {
      return null;
    }
    try {
      return OffsetDateTime.parse(timestamp).withNano(0)
          .format(DateTimeFormatter.ISO_OFFSET_DATE_TIME);
    } catch (DateTimeParseException e) {
      return timestamp;
    }
  }

  public static DetailsView domainDetails(ProjectDomainView domain) {
    return domainDetails(DomainStatusView.fromSavedStatus(domain), describeDnsCheckState(domain));
  }

  public static DetailsView domainDetails(DomainStatusView status) {
    boolean timedOut = status.dnsChecks() == DnsChecksEnum.FAILED
        && isTimeoutReason(status.failureReason());
    return domainDetails(status, timedOut ? msg.domainStatusDnsChecksTimedOut()
        : describeDnsChecks(status.dnsChecks()));
  }

  private static DetailsView domainDetails(DomainStatusView domain, String dnsChecks) {
    return new DetailsView()
        .row("Domain ID", domain.id())
        .row("Domain name", domain.domain())
        .row("DNS checks", dnsChecks)
        .row("Details", describeDnsCheckReason(domain.failureReason()))
        .row("Attempts", domain.attempts() == null ? null : domain.attempts().toString())
        .row("Last checked", formatTimestamp(domain.lastCheckedAt()))
        .row("Next check", formatTimestamp(domain.nextCheckAt()))
        .row("Verified at", formatTimestamp(domain.verifiedAt()));
  }

  public static String formatDomain(DomainView domain) {
    return switch (domain) {
      case ProjectDomainView saved -> domainDetails(saved).render();
      case DomainStatusView status -> formatStatus(status, true);
    };
  }

  static String formatStatus(DomainStatusView status, boolean includeInstructions) {
    DetailsView summary = DomainsSupport.domainDetails(status);
    if (status.tlsCertificate() != null) {
      summary.row("TLS certificate", DomainsSupport.describeTlsCertificate(status.tlsCertificate()))
          .row("Live check at", formatTimestamp(status.checkedAt()));
    }
    TextList records = new TextList();
    boolean needsDnsUpdate = false;
    for (DnsRecordCheckView record : status.records()) {
      needsDnsUpdate |= record.status() == StatusEnum.DNS_RECORD_MISSING
          || record.status() == StatusEnum.DNS_RECORD_VALUE_MISMATCH;
      DetailsView details = new DetailsView()
          .row("Status", DomainsSupport.describeDnsRecord(record.status()));
      DomainsSupport.appendDnsRecordDetails(details, record.type(), record.name(),
          formatExpected(record));
      if (record.status() == StatusEnum.DNS_RECORD_VALUE_MISMATCH
          && !record.found().isEmpty()) {
        details.row("Found value", String.join(", ", record.found()));
      }
      records.item(recordTitle(record), details);
    }
    String recordList = records.render();
    if (includeInstructions && needsDnsUpdate) {
      recordList = DomainsSupport.withDnsInstructions(recordList);
    }
    return recordList.isEmpty() ? summary.render()
        : summary.render() + System.lineSeparator().repeat(2) + recordList;
  }

  public static String recordTitle(DnsRecordCheckView record) {
    if (record.purpose() == null) {
      return msg.domainRecordTitle();
    }
    return switch (record.purpose()) {
      case OWNERSHIP_VERIFICATION -> msg.domainOwnershipRecordTitle();
      case ACME_DELEGATION -> msg.domainAcmeRecordTitle();
    };
  }

  private static String formatExpected(DnsRecordCheckView record) {
    return record.expected().isEmpty() ? "-" : String.join(" or ", record.expected());
  }

  public static String formatDnsRecords(List<DnsRecordView> records) {
    TextList list = new TextList();
    for (DnsRecordView record : records) {
      String title = switch (record.type()) {
        case TXT -> msg.domainOwnershipRecordTitle();
        case CNAME -> msg.domainAcmeRecordTitle();
        case null -> msg.domainRecordTitle();
      };
      DetailsView details = new DetailsView();
      appendDnsRecordDetails(details, record.type(), record.name(), record.value());
      list.item(title, details);
    }
    return withDnsInstructions(list.render());
  }

  public static void appendDnsRecordDetails(DetailsView details, Enum<?> type, String name,
      String expected) {
    details.row("Record type", type == null ? null : type.toString())
        .row("Name", name)
        .row("Expected value", expected);
  }

  public static String withDnsInstructions(String records) {
    return String.join(System.lineSeparator().repeat(2),
        msg.domainDnsSetupInstructions(), records, msg.domainCnameInstructions());
  }

  /** Zone-file lines with absolute names; the DNS provider's default TTL applies. */
  public static String formatDnsZoneFile(List<DnsRecordView> records) {
    return records.stream()
        .map(DomainsSupport::formatDnsZoneRecord)
        .collect(Collectors.joining(System.lineSeparator()));
  }

  static String formatDnsZoneRecord(DnsRecordView record) {
    String value = record.type() == TypeEnum.TXT
        ? "\"" + record.value().replace("\\", "\\\\").replace("\"", "\\\"") + "\""
        : toAbsoluteDnsName(record.value());
    return toAbsoluteDnsName(record.name()) + " IN " + record.type() + " " + value;
  }

  private static String toAbsoluteDnsName(String name) {
    return name.endsWith(".") ? name : name + ".";
  }
}
