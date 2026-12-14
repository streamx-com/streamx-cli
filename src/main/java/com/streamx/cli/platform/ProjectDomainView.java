package com.streamx.cli.platform;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.streamx.cli.platform.domains.generated.model.CheckDomainDns200Response;
import com.streamx.cli.platform.domains.generated.model.CheckDomainDns200Response.StateEnum;
import com.streamx.cli.platform.domains.generated.model.ProjectDomainDnsRecords;
import io.quarkus.runtime.annotations.RegisterForReflection;
import java.util.List;

@RegisterForReflection
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ProjectDomainView(
    String id,
    String domain,
    StateEnum state,
    String failureReason,
    Integer attempts,
    String lastCheckedAt,
    String nextCheckAt,
    String verifiedAt,
    List<DnsRecordView> dnsRecords
) {

  public static ProjectDomainView from(CheckDomainDns200Response domain) {
    return new ProjectDomainView(
        domain.getId(),
        domain.getDomain(),
        domain.getState(),
        domain.getFailureReason(),
        domain.getAttempts(),
        domain.getLastCheckedAt(),
        domain.getNextCheckAt(),
        domain.getVerifiedAt(),
        null);
  }

  public static ProjectDomainView fromAdded(ProjectDomainDnsRecords domain) {
    return new ProjectDomainView(domain.getId(), domain.getDomain(), StateEnum.PENDING,
        null, null, null, null, null,
        domain.getDnsRecords().stream().map(DnsRecordView::from).toList());
  }

  public boolean dnsChecksPassed() {
    return state == StateEnum.VERIFIED;
  }

  public boolean failed() {
    return state == StateEnum.FAILED;
  }
}
