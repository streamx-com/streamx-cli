package com.streamx.cli.commands.project.domains.remove;

import static com.streamx.cli.i18n.MessageProvider.msg;

import com.streamx.cli.commands.project.ProjectScopedOptions;
import com.streamx.cli.commands.project.domains.DomainsSupport;
import com.streamx.cli.framework.AbstractSilentCommand;
import com.streamx.cli.framework.CommandResult;
import com.streamx.cli.framework.DeleteConfirmation;
import com.streamx.cli.i18n.MessageProvider;
import com.streamx.cli.platform.PlatformClients;
import com.streamx.cli.platform.PlatformContext;
import com.streamx.cli.platform.ProjectDomainsApi;
import com.streamx.cli.platform.StagedDomainCompletionCandidates;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import picocli.CommandLine;

@CommandLine.Command(
    name = "remove",
    header = "Remove a custom domain from a project",
    description = {
        "Specify a domain ID or name.",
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

  @CommandLine.Option(
      names = {"-f", "--force"},
      description = "Remove without asking for confirmation"
  )
  public boolean force;

  @Override
  public CommandResult<Void> runCommand() {
    PlatformContext.OrgProject context =
        PlatformContext.orgAndProject(scope.orgId, scope.projectId);
    String requested = DomainsSupport.normalizeDomain(idOrDomain);
    try (PlatformClients client = PlatformClients.fromConfig()) {
      ProjectDomainsApi api = new ProjectDomainsApi(client);
      Map<String, String> staged = api.staged(context.org(), context.project());
      Optional<Map.Entry<String, String>> target = staged.entrySet().stream()
          .filter(entry -> requested.equals(entry.getKey())
              || requested.equals(
                  DomainsSupport.normalizeDomain(Objects.toString(entry.getValue(), ""))))
          .findFirst();
      if (target.isEmpty()) {
        System.err.println(msg.domainNotConfigured(requested, context.project()));
        return new CommandResult<>(null);
      }
      String id = target.get().getKey();
      String domain =
          DomainsSupport.normalizeDomain(Objects.toString(target.get().getValue(), id));
      if (!force && api.list(context.org(), context.project()).stream().anyMatch(saved ->
          id.equals(saved.id()) && domain.equals(saved.domain()) && saved.dnsChecksPassed())) {
        System.err.println(msg.domainRemoveWarning(domain));
        DeleteConfirmation.require(force, domain, msg.domainRemoveConfirmPrompt(domain));
      }

      api.remove(context.org(), context.project(), id);
      System.err.println(msg.domainRemoved(domain, context.project()));
    }
    return new CommandResult<>(null);
  }

}
