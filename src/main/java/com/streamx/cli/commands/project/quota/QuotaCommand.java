package com.streamx.cli.commands.project.quota;

import com.streamx.cli.commands.project.quota.list.ListCommand;
import com.streamx.cli.commands.project.quota.requestincrease.RequestIncreaseCommand;
import com.streamx.cli.framework.AbstractCommandGroup;
import picocli.CommandLine;

@CommandLine.Command(
    name = "quota",
    header = "Manage project quotas",
    subcommands = {
        ListCommand.class,
        RequestIncreaseCommand.class
    }
)
public class QuotaCommand extends AbstractCommandGroup {
}
