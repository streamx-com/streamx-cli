package com.streamx.cli.commands.org.invitations.cancel;

import static com.streamx.cli.i18n.MessageProvider.msg;

import com.streamx.cli.framework.AbstractSilentCommand;
import com.streamx.cli.framework.CommandResult;
import com.streamx.cli.framework.StreamxHelp;
import com.streamx.cli.platform.InvitedEmailCompletionCandidates;
import com.streamx.cli.platform.OrgIdCompletionCandidates;
import com.streamx.cli.platform.OrganizationInvitationsApi;
import com.streamx.cli.platform.PlatformClients;
import com.streamx.cli.platform.PlatformContext;
import picocli.CommandLine;

@CommandLine.Command(
    name = "cancel",
    header = "Cancel a pending organization invitation"
)
public class CancelCommand extends AbstractSilentCommand {

  @CommandLine.Option(
      names = "--org",
      paramLabel = "<orgId>",
      description = {"Organization ID", StreamxHelp.ORG_DEFAULT, StreamxHelp.ORG_ENV},
      completionCandidates = OrgIdCompletionCandidates.class
  )
  public String orgId;

  @CommandLine.Parameters(
      index = "0",
      description = "Invited email address",
      completionCandidates = InvitedEmailCompletionCandidates.class
  )
  public String email;

  @Override
  public CommandResult<Void> runCommand() {
    orgId = PlatformContext.requireOrg(orgId);
    try (PlatformClients client = PlatformClients.fromConfig()) {
      new OrganizationInvitationsApi(client).cancel(orgId, email);
    }
    System.err.println(msg.orgInvitationCancelled(email));
    return new CommandResult<>(null);
  }
}
