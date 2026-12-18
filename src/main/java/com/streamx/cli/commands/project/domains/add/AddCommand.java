package com.streamx.cli.commands.project.domains.add;

import static com.streamx.cli.i18n.MessageProvider.msg;

import com.streamx.cli.commands.project.ProjectScopedOptions;
import com.streamx.cli.commands.project.domains.DomainsSupport;
import com.streamx.cli.framework.AbstractCommand;
import com.streamx.cli.framework.CommandResult;
import com.streamx.cli.framework.DetailsView;
import com.streamx.cli.i18n.MessageProvider;
import com.streamx.cli.platform.DnsRecordView;
import com.streamx.cli.platform.PlatformClients;
import com.streamx.cli.platform.PlatformContext;
import com.streamx.cli.platform.ProjectDomainsApi;
import com.streamx.cli.platform.generated.model.ProjectDomainDnsRecords;
import picocli.CommandLine;

@CommandLine.Command(
    name = "add",
    header = "Add a custom domain to a project",
    description = {
        "Reusing an ID replaces its domain name in the staged configuration.",
        "Each domain name must have only one ID when you apply changes.",
        "",
        MessageProvider.STAGING_CHANGES_NOTE,
        MessageProvider.STAGING_CHANGES_HELP
    },
    footer = {
        "",
        "Examples:",
        "  streamx project domains add shop shop.example.com",
        "  streamx project domains add blog blog.example.com -o json"
    }
)
public class AddCommand extends AbstractCommand<ProjectDomainDnsRecords> {

  @CommandLine.Parameters(
      index = "0",
      arity = "1",
      paramLabel = "<id>",
      description = "Domain ID to add or replace, such as shop"
  )
  public String id;

  @CommandLine.Parameters(
      index = "1",
      arity = "1",
      paramLabel = "<domain>",
      description = "Domain name to add, such as shop.example.com"
  )
  public String domainName;

  @CommandLine.Mixin
  ProjectScopedOptions scope;

  @Override
  public String getTextOutput(CommandResult<ProjectDomainDnsRecords> result) {
    ProjectDomainDnsRecords domain = result.getData();
    return System.lineSeparator() + new DetailsView()
        .row("Domain ID", domain.getId())
        .row("Domain name", domain.getDomain())
        .render() + System.lineSeparator().repeat(2)
        + msg.domainVerificationAfterApply() + System.lineSeparator().repeat(2)
        + DomainsSupport.formatDnsRecords(domain.getDnsRecords().stream()
            .map(DnsRecordView::from).toList());
  }

  @Override
  public CommandResult<ProjectDomainDnsRecords> runCommand() {
    PlatformContext.OrgProject context =
        PlatformContext.orgAndProject(scope.orgId, scope.projectId);
    String domain = DomainsSupport.normalizeDomain(domainName);
    try (PlatformClients client = PlatformClients.fromConfig()) {
      ProjectDomainsApi api = new ProjectDomainsApi(client);
      ProjectDomainDnsRecords added = api.add(context.org(), context.project(), id, domain);
      System.err.println(msg.domainAdded(domain, context.project()));
      return new CommandResult<>(added);
    }
  }
}
