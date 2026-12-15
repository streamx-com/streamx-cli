package com.streamx.cli.platform;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.streamx.cli.platform.generated.model.VerifyDomain200Response;
import com.streamx.cli.platform.generated.model.VerifyDomain200Response.StateEnum;
import io.quarkus.runtime.annotations.RegisterForReflection;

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
    String verifiedAt
) implements DomainView {

  public static ProjectDomainView from(VerifyDomain200Response domain) {
    return new ProjectDomainView(
        domain.getId(),
        domain.getDomain(),
        domain.getState(),
        domain.getFailureReason(),
        domain.getAttempts(),
        domain.getLastCheckedAt(),
        domain.getNextCheckAt(),
        domain.getVerifiedAt());
  }

  public boolean dnsChecksPassed() {
    return state == StateEnum.VERIFIED;
  }

  public boolean failed() {
    return state == StateEnum.FAILED;
  }
}
