package com.streamx.cli.platform;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.streamx.cli.platform.generated.model.DomainStatus;
import com.streamx.cli.platform.generated.model.DomainStatus.DnsChecksEnum;
import com.streamx.cli.platform.generated.model.DomainStatus.TlsCertificateEnum;
import io.quarkus.runtime.annotations.RegisterForReflection;
import java.util.List;

@RegisterForReflection
@JsonInclude(JsonInclude.Include.NON_NULL)
public record DomainStatusView(
    String id,
    String domain,
    String checkedAt,
    DnsChecksEnum dnsChecks,
    TlsCertificateEnum tlsCertificate,
    String failureReason,
    Integer attempts,
    String lastCheckedAt,
    String nextCheckAt,
    String verifiedAt,
    List<DnsRecordCheckView> records
) {

  public static DomainStatusView from(ProjectDomainView saved, DomainStatus status) {
    return new DomainStatusView(
        saved.id(),
        status.getDomain(),
        status.getCheckedAt(),
        status.getDnsChecks(),
        status.getTlsCertificate(),
        saved.failureReason(), saved.attempts(), saved.lastCheckedAt(), saved.nextCheckAt(),
        saved.verifiedAt(),
        status.getRecords() == null ? List.of()
            : status.getRecords().stream().map(DnsRecordCheckView::from).toList());
  }

  public static DomainStatusView fromSavedStatus(ProjectDomainView domain) {
    DnsChecksEnum dnsChecks = domain.state() == null ? null : switch (domain.state()) {
      case PENDING -> DnsChecksEnum.PENDING;
      case VERIFIED -> DnsChecksEnum.PASSED;
      case FAILED -> DnsChecksEnum.FAILED;
    };
    return new DomainStatusView(domain.id(), domain.domain(), null, dnsChecks, null,
        domain.failureReason(), domain.attempts(), domain.lastCheckedAt(), domain.nextCheckAt(),
        domain.verifiedAt(), List.of());
  }

  /** Saved verification alone cannot establish readiness without a live TLS check. */
  public Boolean getReady() {
    if (tlsCertificate == null) {
      return null;
    }
    return dnsChecks == DnsChecksEnum.PASSED
        && tlsCertificate == TlsCertificateEnum.TLS_CERTIFICATE_READY
        && records.stream().allMatch(DnsRecordCheckView::inPlace);
  }
}
