package com.streamx.cli.commands.project.domains.getzonefile;

import com.streamx.cli.commands.project.ProjectScopedOptions;
import com.streamx.cli.commands.project.domains.DomainsSupport;
import com.streamx.cli.framework.AbstractCommand;
import com.streamx.cli.framework.CommandResult;
import com.streamx.cli.framework.CommonOptions;
import com.streamx.cli.platform.DnsRecordView;
import com.streamx.cli.platform.DomainCompletionCandidates;
import com.streamx.cli.platform.PlatformClients;
import com.streamx.cli.platform.PlatformContext;
import com.streamx.cli.platform.ProjectDomainView;
import com.streamx.cli.platform.ProjectDomainsApi;
import java.util.List;
import picocli.CommandLine;

@CommandLine.Command(
    name = "get-zone-file",
    header = "Print required DNS records in zone-file format",
    description = "Export records for published domains without running DNS or TLS checks.",
    footer = {
        "",
        "Examples:",
        "  streamx project domains get-zone-file > domains.zone",
        "  streamx project domains get-zone-file shop",
        "  streamx project domains get-zone-file shop,blog.example.com > selected.zone"
    }
)
public class GetZoneFileCommand extends AbstractCommand<String> {

  @CommandLine.Parameters(
      index = "0",
      arity = "0..1",
      split = ",",
      paramLabel = "<domain>",
      completionCandidates = DomainCompletionCandidates.class,
      description = {"Comma-separated domain IDs or names", "  Default: all published domains"}
  )
  public List<String> idsOrDomains;

  @CommandLine.Mixin
  ProjectScopedOptions scope;

  @Override
  public List<String> getHiddenOptions() {
    return List.of(CommonOptions.OUTPUT_LONG);
  }

  @Override
  public String getTextOutput(CommandResult<String> result) {
    return result.getData();
  }

  @Override
  public CommandResult<String> runCommand() {
    PlatformContext.OrgProject context =
        PlatformContext.orgAndProject(scope.orgId, scope.projectId);

    try (PlatformClients client = PlatformClients.fromConfig()) {
      ProjectDomainsApi api = new ProjectDomainsApi(client);
      List<ProjectDomainView> published = api.list(context.org(), context.project());
      List<ProjectDomainView> domains = idsOrDomains == null ? published : idsOrDomains.stream()
          .map(DomainsSupport::normalizeDomain)
          .map(value -> DomainsSupport.getByDomainName(published, value, context.project()))
          .distinct()
          .toList();

      return new CommandResult<>(DomainsSupport.formatDnsZoneFile(domains.stream()
          .map(domain -> api.dnsRecords(context.org(), context.project(), domain.domain()))
          .flatMap(domain -> domain.getDnsRecords().stream())
          .map(DnsRecordView::from)
          .toList()));
    }
  }
}
