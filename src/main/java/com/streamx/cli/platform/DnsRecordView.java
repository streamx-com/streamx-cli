package com.streamx.cli.platform;

import com.streamx.cli.platform.domains.generated.model.ProjectDomainDnsRecordsDnsRecordsInner;
import com.streamx.cli.platform.domains.generated.model.ProjectDomainDnsRecordsDnsRecordsInner.TypeEnum;
import io.quarkus.runtime.annotations.RegisterForReflection;

@RegisterForReflection
public record DnsRecordView(TypeEnum type, String name, String value) {

  public static DnsRecordView from(ProjectDomainDnsRecordsDnsRecordsInner record) {
    return new DnsRecordView(
        record.getType(),
        record.getName(),
        record.getValue());
  }
}
