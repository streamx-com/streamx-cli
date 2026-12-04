package com.streamx.cli.commands.project.config.changes;

import static com.streamx.cli.i18n.MessageProvider.msg;

import com.fasterxml.jackson.databind.JsonNode;
import com.streamx.cli.commands.project.config.ConfigRequestCommand;
import com.streamx.cli.framework.AbstractCommandGroup;
import com.streamx.cli.framework.CliException;
import com.streamx.cli.framework.CommandResult;
import com.streamx.cli.framework.TextTable;
import com.streamx.cli.platform.PlatformContext;
import com.streamx.cli.platform.ProjectConfigApi;
import java.util.ArrayList;
import java.util.List;
import picocli.CommandLine;

@CommandLine.Command(
    name = "changes",
    header = "Manage local configuration changes",
    subcommands = {ChangesCommand.Show.class, ChangesCommand.Apply.class,
        ChangesCommand.Discard.class}
)
public class ChangesCommand extends AbstractCommandGroup {

  @CommandLine.Command(
      name = "show",
      header = "Show local changes against the desired configuration",
      description = "JSON and YAML output include the full staged configuration."
  )
  public static class Show extends ConfigRequestCommand {

    @CommandLine.Option(names = "--filter", paramLabel = "<pointer>",
        description = "Filter changes by JSON Pointer (RFC 6901), "
            + "for example: --filter /clusters/eu-west-par-processing/enabled")
    String filter;

    @Override
    protected JsonNode request(ProjectConfigApi api, PlatformContext.OrgProject context) {
      return api.changes(context.org(), context.project(), filter);
    }

    @Override
    public String getTextOutput(CommandResult<JsonNode> result) {
      return formatChanges(result.getData());
    }
  }

  private static String formatChanges(JsonNode diff) {
    if (!diff.path("present").asBoolean()) {
      return msg.projectConfigNoLocalChanges();
    }
    List<List<String>> rows = new ArrayList<>();
    for (JsonNode change : diff.path("differences")) {
      rows.add(List.of(
          change.path("operation").asText(),
          change.path("path").asText(),
          change.path("from").asText(""),
          change.path("before").toString(),
          change.path("after").toString()));
    }
    if (rows.isEmpty()) {
      return msg.projectConfigEmptyDiff();
    }
    return TextTable.render(List.of("OPERATION", "PATH", "FROM", "BEFORE", "AFTER"), rows);
  }

  abstract static class ChangeCommand extends ConfigRequestCommand {

    @Override
    protected final JsonNode request(ProjectConfigApi api, PlatformContext.OrgProject context) {
      JsonNode changes = api.changes(context.org(), context.project(), null);
      if (!changes.path("present").asBoolean()) {
        System.err.println(msg.projectConfigNoLocalChanges());
        return null;
      }

      System.err.println(formatChanges(changes));
      System.err.flush();
      String answer = promptForInput(confirmationPrompt(), null);
      if (!"y".equalsIgnoreCase(answer) && !"yes".equalsIgnoreCase(answer)) {
        throw new CliException(msg.projectConfigChangesCancelled());
      }
      return mutate(api, context);
    }

    abstract String confirmationPrompt();

    abstract JsonNode mutate(ProjectConfigApi api, PlatformContext.OrgProject context);
  }

  @CommandLine.Command(name = "apply", header = "Apply local configuration changes")
  public static class Apply extends ChangeCommand {

    @Override
    String confirmationPrompt() {
      return msg.projectConfigApplyConfirm();
    }

    @Override
    JsonNode mutate(ProjectConfigApi api, PlatformContext.OrgProject context) {
      return api.apply(context.org(), context.project());
    }

    @Override
    public String getTextOutput(CommandResult<JsonNode> result) {
      JsonNode applied = result.getData();
      return applied == null ? "" : msg.projectConfigApplied(applied.path("generation").asLong());
    }
  }

  @CommandLine.Command(name = "discard", header = "Discard local configuration changes")
  public static class Discard extends ChangeCommand {

    @Override
    String confirmationPrompt() {
      return msg.projectConfigDiscardConfirm();
    }

    @Override
    JsonNode mutate(ProjectConfigApi api, PlatformContext.OrgProject context) {
      api.discard(context.org(), context.project());
      return null;
    }

    @Override
    public String getTextOutput(CommandResult<JsonNode> result) {
      return "";
    }
  }
}
