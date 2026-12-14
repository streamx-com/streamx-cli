package com.streamx.cli.commands.project.domains.add;

import static com.streamx.cli.i18n.MessageProvider.msg;

import com.streamx.cli.commands.project.domains.DomainsSupport;
import com.streamx.cli.commands.project.repo.ProjectScopedOptions;
import com.streamx.cli.framework.AbstractCommand;
import com.streamx.cli.framework.CommandResult;
import com.streamx.cli.framework.DetailsView;
import com.streamx.cli.platform.PlatformClients;
import com.streamx.cli.platform.PlatformContext;
import com.streamx.cli.platform.ProjectDomainView;
import com.streamx.cli.platform.ProjectDomainsApi;
import java.util.List;
import java.util.stream.Collectors;
import picocli.CommandLine;

@CommandLine.Command(
    name = "add",
    header = "Stage a custom domain for a project"
)
public class AddCommand extends AbstractCommand<List<ProjectDomainView>> {

  @CommandLine.Parameters(
      index = "0",
      arity = "1",
      paramLabel = "<id>",
      description = "Unique ID within the project, such as shop"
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
  public String getTextOutput(CommandResult<List<ProjectDomainView>> result) {
    if (result.getData().isEmpty()) {
      return "";
    }
    String separator = System.lineSeparator().repeat(2);
    return result.getData().stream()
        .map(domain -> new DetailsView()
            .row("Domain ID", domain.id())
            .row("Domain name", domain.domain())
            .render() + separator + DomainsSupport.formatDnsRecordsTable(domain.dnsRecords()))
        .collect(Collectors.joining(separator));
  }

  @Override
  public CommandResult<List<ProjectDomainView>> runCommand() {
    PlatformContext.OrgProject context =
        PlatformContext.orgAndProject(scope.orgId, scope.projectId);
    String domain = DomainsSupport.normalizeDomain(domainName);
    try (PlatformClients client = PlatformClients.fromConfig()) {
      ProjectDomainsApi api = new ProjectDomainsApi(client);
      ProjectDomainView added = api.add(context.org(), context.project(), id, domain);
      System.err.println(msg.domainAdded(domain, context.project()));
      return new CommandResult<>(List.of(added));
    }
  }
}
