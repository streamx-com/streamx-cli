package com.streamx.cli.platform;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.streamx.cli.platform.domains.generated.model.DomainStatus;
import com.streamx.cli.platform.domains.generated.model.DomainStatus.DnsChecksEnum;
import com.streamx.cli.platform.domains.generated.model.DomainStatus.TlsCertificateEnum;
import io.quarkus.runtime.annotations.RegisterForReflection;
import java.util.List;

@RegisterForReflection
public record DomainStatusView(
    String id,
    String domain,
    String checkedAt,
    DnsChecksEnum dnsChecks,
    @JsonInclude(JsonInclude.Include.NON_NULL) TlsCertificateEnum tlsCertificate,
    List<DnsRecordCheckView> records
) {

  public static DomainStatusView from(String id, DomainStatus status) {
    return new DomainStatusView(
        id,
        status.getDomain(),
        status.getCheckedAt(),
        status.getDnsChecks(),
        status.getTlsCertificate(),
        status.getRecords() == null ? List.of()
            : status.getRecords().stream().map(DnsRecordCheckView::from).toList());
  }

  public static DomainStatusView fromSavedStatus(ProjectDomainView domain) {
    DnsChecksEnum dnsChecks = domain.state() == null ? null : switch (domain.state()) {
      case PENDING -> DnsChecksEnum.PENDING;
      case VERIFIED -> DnsChecksEnum.PASSED;
      case FAILED -> DnsChecksEnum.FAILED;
    };
    return new DomainStatusView(domain.id(), domain.domain(), domain.lastCheckedAt(), dnsChecks,
        null, List.of());
  }

  public boolean isSetupComplete() {
    return dnsChecks == DnsChecksEnum.PASSED
        && tlsCertificate == TlsCertificateEnum.TLS_CERTIFICATE_READY
        && records.stream().allMatch(DnsRecordCheckView::inPlace);
  }
}
