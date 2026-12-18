package com.streamx.cli.commands.project.domains.remove;

import static com.streamx.cli.i18n.MessageProvider.msg;

import com.streamx.cli.commands.project.ProjectScopedOptions;
import com.streamx.cli.commands.project.domains.DomainsSupport;
import com.streamx.cli.framework.AbstractSilentCommand;
import com.streamx.cli.framework.CliException;
import com.streamx.cli.framework.CommandResult;
import com.streamx.cli.i18n.MessageProvider;
import com.streamx.cli.platform.PlatformClients;
import com.streamx.cli.platform.PlatformContext;
import com.streamx.cli.platform.ProjectDomainsApi;
import com.streamx.cli.platform.StagedDomainCompletionCandidates;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import picocli.CommandLine;

@CommandLine.Command(
    name = "remove",
    header = "Remove a custom domain for a project",
    description = {
        "Specify a domain ID or name.",
        "Removing a verified domain stops the project from serving it once the change is applied.",
        "",
        MessageProvider.STAGING_CHANGES_NOTE,
        MessageProvider.STAGING_CHANGES_HELP
    },
    footer = {
        "",
        "Examples:",
        "  streamx project domains remove shop",
        "  streamx project domains remove shop.example.com"
    }
)
public class RemoveCommand extends AbstractSilentCommand {

  @CommandLine.Parameters(
      index = "0",
      paramLabel = "<domain>",
      completionCandidates = StagedDomainCompletionCandidates.class,
      description = "Domain ID or domain name"
  )
  public String idOrDomain;

  @CommandLine.Mixin
  ProjectScopedOptions scope;

  @Override
  public CommandResult<Void> runCommand() {
    PlatformContext.OrgProject context =
        PlatformContext.orgAndProject(scope.orgId, scope.projectId);
    String requested = DomainsSupport.normalizeDomain(idOrDomain);
    try (PlatformClients client = PlatformClients.fromConfig()) {
      ProjectDomainsApi api = new ProjectDomainsApi(client);
      Map<String, String> staged = api.staged(context.org(), context.project());
      List<String> matches = staged.entrySet().stream()
          .filter(entry -> requested.equals(entry.getKey())
              || requested.equals(
                  DomainsSupport.normalizeDomain(Objects.toString(entry.getValue(), ""))))
          .map(Map.Entry::getKey)
          .sorted()
          .toList();
      if (matches.size() > 1) {
        throw new CliException(msg.ambiguousDomainRemoval(requested, String.join(", ", matches)));
      }
      if (matches.isEmpty()) {
        System.err.println(msg.domainNotConfigured(requested, context.project()));
        return new CommandResult<>(null);
      }
      String id = matches.getFirst();
      String domain =
          DomainsSupport.normalizeDomain(Objects.toString(staged.get(id), id));
      api.remove(context.org(), context.project(), id);
      System.err.println(msg.domainRemoved(domain, context.project()));
    }
    return new CommandResult<>(null);
  }

}
