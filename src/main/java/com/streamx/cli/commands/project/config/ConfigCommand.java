package com.streamx.cli.commands.project.config;

import com.streamx.cli.commands.project.config.changes.ChangesCommand;
import com.streamx.cli.framework.AbstractCommandGroup;
import com.streamx.cli.platform.PlatformContext;
import com.streamx.cli.platform.ProjectConfigApi;
import com.streamx.cli.platform.generated.model.CloudConfigSpec;
import picocli.CommandLine;

@CommandLine.Command(
    name = "config",
    header = "Manage project configuration",
    subcommands = {ConfigCommand.Show.class, ChangesCommand.class}
)
public class ConfigCommand extends AbstractCommandGroup {

  @CommandLine.Command(name = "show", header = "Show project configuration",
      description = "Shows the live configuration unless you specify --desired.")
  public static class Show extends ConfigRequestCommand<CloudConfigSpec> {

    @CommandLine.ArgGroup
    ConfigView view;

    static class ConfigView {

      @CommandLine.Option(names = "--live", description = "Show live configuration")
      boolean live;

      @CommandLine.Option(names = "--desired", description = "Show desired configuration")
      boolean desired;
    }

    @Override
    protected CloudConfigSpec request(ProjectConfigApi api, PlatformContext.OrgProject context) {
      if (view != null && view.desired) {
        return api.desired(context.org(), context.project());
      }
      return api.live(context.org(), context.project());
    }
  }
}
