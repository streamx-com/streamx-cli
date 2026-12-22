package com.streamx.cli.commands.project.config.changes;

import static com.streamx.cli.i18n.MessageProvider.msg;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.streamx.cli.commands.project.config.ConfigRequestCommand;
import com.streamx.cli.config.Contexts;
import com.streamx.cli.framework.AbstractCommandGroup;
import com.streamx.cli.framework.CliException;
import com.streamx.cli.framework.CommandResult;
import com.streamx.cli.framework.InteractiveConfirmation;
import com.streamx.cli.framework.TextTable;
import com.streamx.cli.platform.PlatformContext;
import com.streamx.cli.platform.ProjectConfigApi;
import com.streamx.cli.platform.generated.model.CloudConfigDiffResponse;
import com.streamx.cli.platform.generated.model.CloudConfigDiffResponseDifferencesInner;
import com.streamx.cli.platform.generated.model.CloudConfigSpec;
import com.streamx.cli.platform.generated.model.ValidationResult;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.StringJoiner;
import picocli.CommandLine;

@CommandLine.Command(
    name = "changes",
    header = "Manage staged configuration changes",
    subcommands = {ChangesCommand.Show.class, ChangesCommand.Validate.class,
        ChangesCommand.Apply.class, ChangesCommand.Discard.class}
)
public class ChangesCommand extends AbstractCommandGroup {

  private static final ObjectMapper MAPPER = new ObjectMapper();

  @CommandLine.Command(
      name = "show",
      header = "Show local changes against the desired configuration",
      description = "JSON and YAML output include the full staged configuration."
  )
  public static class Show extends ConfigRequestCommand<CloudConfigDiffResponse> {

    @CommandLine.Option(names = "--filter", paramLabel = "<pointer>",
        description = "Filter changes by JSON Pointer (RFC 6901), "
            + "for example: --filter /clusters/eu-west-par-processing/enabled")
    String filter;

    @Override
    protected CloudConfigDiffResponse request(
        ProjectConfigApi api, PlatformContext.OrgProject context) {
      return api.changes(context.org(), context.project(), filter);
    }

    @Override
    public String getTextOutput(CommandResult<CloudConfigDiffResponse> result) {
      return formatChanges(result.getData());
    }
  }

  private static String formatChanges(CloudConfigDiffResponse diff) {
    if (!Boolean.TRUE.equals(diff.getPresent())) {
      return msg.projectConfigNoLocalChanges();
    }
    List<CloudConfigDiffResponseDifferencesInner> differences = diff.getDifferences();
    if (differences == null || differences.isEmpty()) {
      return msg.projectConfigEmptyDiff();
    }
    List<List<String>> rows = new ArrayList<>();
    for (CloudConfigDiffResponseDifferencesInner change : differences) {
      rows.add(List.of(
          Objects.toString(change.getOperation(), ""),
          Objects.toString(change.getPath(), ""),
          Objects.toString(change.getFrom(), ""),
          MAPPER.valueToTree(change.getBefore()).toString(),
          MAPPER.valueToTree(change.getAfter()).toString()));
    }
    return TextTable.render(List.of("OPERATION", "PATH", "FROM", "BEFORE", "AFTER"), rows);
  }

  @CommandLine.Command(
      name = "validate",
      header = "Validate the staged configuration without applying it",
      description = "Exit with code 1 if validation fails."
  )
  public static class Validate extends ConfigRequestCommand<ValidationResult> {

    @Override
    protected ValidationResult request(ProjectConfigApi api, PlatformContext.OrgProject context) {
      return api.validate(context.org(), context.project());
    }

    @Override
    public CommandResult<ValidationResult> runCommand() {
      CommandResult<ValidationResult> result = super.runCommand();
      if (!Boolean.TRUE.equals(result.getData().getValid())) {
        result.setExitCodeOverride(1);
      }
      return result;
    }

    @Override
    public String getTextOutput(CommandResult<ValidationResult> result) {
      ValidationResult validation = result.getData();
      return Boolean.TRUE.equals(validation.getValid())
          ? msg.projectConfigValid() : formatValidationErrors(validation);
    }
  }

  private static String formatValidationErrors(ValidationResult validation) {
    StringJoiner lines = new StringJoiner(System.lineSeparator());
    lines.add(msg.projectConfigInvalid());
    if (validation.getErrors() != null) {
      validation.getErrors().forEach(error ->
          lines.add("  " + error.getField() + ": " + error.getMessage()));
    }
    return lines.toString();
  }

  abstract static class ChangeCommand<T> extends ConfigRequestCommand<T> {

    @CommandLine.Option(names = {"-y", "--yes"}, description = "Skip the confirmation prompt")
    private boolean yes;

    @Override
    protected final T request(ProjectConfigApi api, PlatformContext.OrgProject context) {
      CloudConfigDiffResponse changes = api.changes(context.org(), context.project(), null);
      if (!Boolean.TRUE.equals(changes.getPresent())) {
        System.err.println(msg.projectConfigNoLocalChanges());
        return null;
      }

      System.err.println(String.join(System.lineSeparator(),
          msg.currentContextHeader(Contexts.getActiveContext()),
          msg.currentOrgHeader(context.org()),
          msg.currentProjectHeader(context.project()),
          "",
          formatChanges(changes)));
      System.err.flush();
      if (!yes) {
        confirm(api, context);
      }
      return mutate(api, context);
    }

    abstract void confirm(ProjectConfigApi api, PlatformContext.OrgProject context);

    abstract T mutate(ProjectConfigApi api, PlatformContext.OrgProject context);
  }

  @CommandLine.Command(name = "apply", header = "Apply local configuration changes")
  public static class Apply extends ChangeCommand<CloudConfigSpec> {

    @Override
    void confirm(ProjectConfigApi api, PlatformContext.OrgProject context) {
      ValidationResult validation = api.validate(context.org(), context.project());
      if (!Boolean.TRUE.equals(validation.getValid())) {
        throw new CliException(formatValidationErrors(validation));
      }
      InteractiveConfirmation.requireYes(
          msg.projectConfigApplyConfirm(), msg.projectConfigChangesCancelled());
    }

    @Override
    CloudConfigSpec mutate(ProjectConfigApi api, PlatformContext.OrgProject context) {
      return api.apply(context.org(), context.project());
    }

    @Override
    public String getTextOutput(CommandResult<CloudConfigSpec> result) {
      CloudConfigSpec applied = result.getData();
      return applied == null ? ""
          : msg.projectConfigApplied(Objects.requireNonNullElse(applied.getGeneration(), 0L));
    }
  }

  @CommandLine.Command(name = "discard", header = "Discard local configuration changes")
  public static class Discard extends ChangeCommand<Void> {

    @Override
    void confirm(ProjectConfigApi api, PlatformContext.OrgProject context) {
      InteractiveConfirmation.requireYes(
          msg.projectConfigDiscardConfirm(), msg.projectConfigChangesCancelled());
    }

    @Override
    Void mutate(ProjectConfigApi api, PlatformContext.OrgProject context) {
      api.discard(context.org(), context.project());
      return null;
    }

    @Override
    public String getTextOutput(CommandResult<Void> result) {
      return "";
    }
  }
}
