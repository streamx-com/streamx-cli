package com.streamx.cli.commands.project.domains.list;

import static com.streamx.cli.i18n.MessageProvider.msg;

import com.streamx.cli.commands.project.ProjectScopedOptions;
import com.streamx.cli.commands.project.domains.DomainsSupport;
import com.streamx.cli.framework.AbstractCommand;
import com.streamx.cli.framework.CommandResult;
import com.streamx.cli.framework.TextTable;
import com.streamx.cli.platform.PlatformClients;
import com.streamx.cli.platform.PlatformContext;
import com.streamx.cli.platform.ProjectDomainView;
import com.streamx.cli.platform.ProjectDomainsApi;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;
import picocli.CommandLine;

@CommandLine.Command(
    name = "list",
    header = "List published custom domains and their status",
    description = "Use 'project config changes show' to review staged changes.",
    footer = {
        "",
        "Examples:",
        "  streamx project domains list",
        "  streamx project domains list --quiet",
        "  streamx project domains list -o json"
    }
)
public class ListCommand extends AbstractCommand<List<ProjectDomainView>> {

  @CommandLine.Mixin
  ProjectScopedOptions scope;

  @CommandLine.Option(
      names = {"-q", "--quiet"},
      description = "Print domain names only, one per line"
  )
  public boolean quiet;

  @Override
  public String getTextOutput(CommandResult<List<ProjectDomainView>> result) {
    List<ProjectDomainView> domains = result.getData();

    if (quiet) {
      return domains.stream()
          .map(ProjectDomainView::domain)
          .collect(Collectors.joining("\n"));
    }

    if (domains.isEmpty()) {
      return msg.domainsListEmpty();
    }

    return TextTable.render(
        List.of("DOMAIN ID", "DOMAIN NAME", "STATUS", "DETAILS", "NEXT CHECK"),
        domains.stream()
            .map(domain -> Arrays.asList(
                domain.id(),
                domain.domain(),
                DomainsSupport.describeDnsCheckState(domain),
                DomainsSupport.dnsChecksTimedOut(domain) ? null
                    : DomainsSupport.describeDnsCheckReason(domain.failureReason()),
                // Verified and failed domains are not checked again.
                domain.dnsChecksPassed() || domain.failed()
                    ? null : DomainsSupport.formatTimestamp(domain.nextCheckAt())))
            .toList());
  }

  @Override
  public CommandResult<List<ProjectDomainView>> runCommand() {
    PlatformContext.OrgProject context =
        PlatformContext.orgAndProject(scope.orgId, scope.projectId);
    try (PlatformClients client = PlatformClients.fromConfig()) {
      return new CommandResult<>(
          new ProjectDomainsApi(client).list(context.org(), context.project()));
    }
  }
}
