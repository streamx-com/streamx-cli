package com.streamx.cli.commands.project.domains;

import com.streamx.cli.commands.project.domains.add.AddCommand;
import com.streamx.cli.commands.project.domains.get.GetCommand;
import com.streamx.cli.commands.project.domains.getzonefile.GetZoneFileCommand;
import com.streamx.cli.commands.project.domains.list.ListCommand;
import com.streamx.cli.commands.project.domains.remove.RemoveCommand;
import com.streamx.cli.commands.project.domains.verify.VerifyCommand;
import com.streamx.cli.framework.AbstractCommandGroup;
import com.streamx.cli.i18n.MessageProvider;
import picocli.CommandLine;

@CommandLine.Command(
    name = "domains",
    header = "Manage the custom domains of a project",
    description = {
        "Adding or removing a domain stages the change without applying it.",
        MessageProvider.STAGING_CHANGES_HELP
    },
    footer = {
        "",
        "Examples:",
        "  streamx project domains list",
        "  streamx project domains add shop shop.example.com"
    },
    subcommands = {
        ListCommand.class,
        GetCommand.class,
        AddCommand.class,
        RemoveCommand.class,
        VerifyCommand.class,
        GetZoneFileCommand.class
    }
)
public class DomainsCommand extends AbstractCommandGroup {
}
