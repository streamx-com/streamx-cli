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
import java.util.TreeSet;
import java.util.stream.IntStream;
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

    @CommandLine.Option(names = "--operations",
        description = "Show stored edits with zero-based indexes for discard --index")
    boolean operations;

    @Override
    protected CloudConfigDiffResponse request(
        ProjectConfigApi api, PlatformContext.OrgProject context) {
      if (operations && filter != null) {
        throw new CliException(msg.projectConfigOperationsWithFilter());
      }
      return api.changes(context.org(), context.project(), filter);
    }

    @Override
    public String getTextOutput(CommandResult<CloudConfigDiffResponse> result) {
      CloudConfigDiffResponse changes = result.getData();
      if (operations && Boolean.TRUE.equals(changes.getPresent())) {
        requireOperations(changes);
        return formatOperations(changes.getOperations(),
            IntStream.range(0, changes.getOperations().size()).boxed().toList());
      }
      return formatChanges(changes);
    }
  }

  private static String formatChanges(CloudConfigDiffResponse diff) {
    if (!Boolean.TRUE.equals(diff.getPresent())) {
      return msg.projectConfigNoLocalChanges();
    }
    List<CloudConfigDiffResponseDifferencesInner> differences = diff.getDifferences();
    return formatOperations(differences, null);
  }

  private static void requireOperations(CloudConfigDiffResponse changes) {
    if (changes.getRevision() == null || changes.getOperations() == null) {
      throw new CliException(msg.projectConfigOperationsUnavailable());
    }
  }

  private static String formatOperations(
      List<CloudConfigDiffResponseDifferencesInner> differences, List<Integer> indexes) {
    if (differences == null || differences.isEmpty()) {
      return msg.projectConfigEmptyDiff();
    }
    List<List<String>> rows = new ArrayList<>();
    List<String> headers = new ArrayList<>(List.of("OPERATION", "PATH", "FROM", "BEFORE", "AFTER"));
    if (indexes != null) {
      headers.addFirst("INDEX");
    }
    for (int i = 0; i < (indexes == null ? differences.size() : indexes.size()); i++) {
      int index = indexes == null ? i : indexes.get(i);
      CloudConfigDiffResponseDifferencesInner change = differences.get(index);
      List<String> row = new ArrayList<>();
      if (indexes != null) {
        row.add(Integer.toString(index));
      }
      row.addAll(List.of(
          Objects.toString(change.getOperation(), ""),
          Objects.toString(change.getPath(), ""),
          Objects.toString(change.getFrom(), ""),
          MAPPER.valueToTree(change.getBefore()).toString(),
          MAPPER.valueToTree(change.getAfter()).toString()));
      rows.add(row);
    }
    return TextTable.render(headers, rows);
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
      if (Boolean.TRUE.equals(validation.getValid())) {
        return msg.projectConfigValid();
      }
      StringJoiner lines = new StringJoiner(System.lineSeparator());
      lines.add(msg.projectConfigInvalid());
      validation.getErrors().forEach(error ->
          lines.add("  " + error.getField() + ": " + error.getMessage()));
      return lines.toString();
    }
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
          preview(changes)));
      System.err.flush();
      if (!yes) {
        InteractiveConfirmation.requireYes(
            confirmationPrompt(), msg.projectConfigChangesCancelled());
      }
      return mutate(api, context, changes.getRevision());
    }

    String preview(CloudConfigDiffResponse changes) {
      return formatChanges(changes);
    }

    abstract String confirmationPrompt();

    abstract T mutate(ProjectConfigApi api, PlatformContext.OrgProject context, String revision);
  }

  @CommandLine.Command(name = "apply", header = "Apply local configuration changes")
  public static class Apply extends ChangeCommand<CloudConfigSpec> {

    @Override
    String confirmationPrompt() {
      return msg.projectConfigApplyConfirm();
    }

    @Override
    CloudConfigSpec mutate(ProjectConfigApi api, PlatformContext.OrgProject context,
        String revision) {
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

    @CommandLine.Option(names = "--path", paramLabel = "<pointer>", split = ",",
        description = "Discard edits at or below the specified JSON Pointers. "
            + "Separate multiple paths with commas.")
    List<String> paths;

    @CommandLine.Option(names = "--index", paramLabel = "<index>", split = ",",
        description = "Discard edits by zero-based index from changes show --operations. "
            + "Separate multiple indexes with commas. Cannot be combined with --path.")
    List<Integer> indexes;

    @Override
    String preview(CloudConfigDiffResponse changes) {
      if (paths == null && indexes == null) {
        return super.preview(changes);
      }
      if (paths != null && indexes != null) {
        throw new CliException(msg.projectConfigMixedSelectors());
      }
      requireOperations(changes);
      List<CloudConfigDiffResponseDifferencesInner> operations = changes.getOperations();
      TreeSet<Integer> selected = new TreeSet<>();
      if (indexes != null) {
        for (int index : indexes) {
          if (index < 0 || index >= operations.size()) {
            throw new CliException(msg.projectConfigInvalidIndex(index));
          }
          selected.add(index);
        }
      } else {
        for (String path : paths) {
          selected.addAll(matchingIndexes(operations, path));
        }
      }
      return formatOperations(operations, List.copyOf(selected));
    }

    private static List<Integer> matchingIndexes(
        List<CloudConfigDiffResponseDifferencesInner> operations, String path) {
      if (!path.matches("/(?:[^~]|~[01])*")) {
        throw new CliException(msg.projectConfigInvalidPath());
      }
      List<Integer> matches = new ArrayList<>();
      for (int i = 0; i < operations.size(); i++) {
        String target = operations.get(i).getPath();
        if (path.equals(target) || target.startsWith(path + "/")) {
          matches.add(i);
        }
      }
      if (matches.isEmpty()) {
        throw new CliException(msg.projectConfigNoMatchingOperations(path));
      }
      return matches;
    }

    @Override
    String confirmationPrompt() {
      return msg.projectConfigDiscardConfirm();
    }

    @Override
    Void mutate(ProjectConfigApi api, PlatformContext.OrgProject context, String revision) {
      if (paths != null) {
        api.discardPaths(context.org(), context.project(), revision, paths);
      } else if (indexes != null) {
        api.discardIndexes(context.org(), context.project(), revision, indexes);
      } else {
        api.discard(context.org(), context.project());
      }
      return null;
    }

    @Override
    public String getTextOutput(CommandResult<Void> result) {
      return "";
    }
  }
}
