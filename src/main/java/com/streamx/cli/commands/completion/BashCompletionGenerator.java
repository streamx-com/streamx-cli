package com.streamx.cli.commands.completion;

import com.streamx.cli.commands.settings.SettingsKeyCompletionCandidates;
import com.streamx.cli.commands.settings.SettingsSetKeyCompletionCandidates;
import com.streamx.cli.commands.settings.eventtemplates.NonDefaultTemplateIdCompletionCandidates;
import com.streamx.cli.commands.settings.eventtemplates.RegisteredTemplateIdCompletionCandidates;
import com.streamx.cli.commands.settings.eventtemplates.TemplateIdCompletionCandidates;
import com.streamx.cli.platform.ClusterIdCompletionCandidates;
import com.streamx.cli.platform.DomainCompletionCandidates;
import com.streamx.cli.platform.StagedDomainCompletionCandidates;
import java.util.HashMap;
import java.util.Map;
import picocli.AutoComplete;
import picocli.CommandLine;
import picocli.CommandLine.Model.CommandSpec;
import picocli.CommandLine.Model.PositionalParamSpec;

/**
 * Adds dynamic positional and organization/project option candidates to picocli's bash script.
 * Candidates are resolved at completion time by shelling out to one
 * of the {@code __complete-*} hidden subcommands. This mirrors what
 * {@link ZshCompletionGenerator} does for zsh.
 */
public final class BashCompletionGenerator {

  private BashCompletionGenerator() {
  }

  public static String generate(String programName, CommandLine commandLine) {
    String picocliOutput = AutoComplete.bash(programName, commandLine)
        .replace("    if [[ \"${optionsWithArgs}\" =~ ${previousWord} ]]; then", """
                if [[ "${previousWord}" == *=* \\
                    && "${optionsWithArgs}" == *"'${previousWord%%=*}'"* ]]; then
                  ((result-=1))
                elif [[ "${optionsWithArgs}" =~ ${previousWord} ]]; then
              """.stripTrailing())
        .replace("((result-=2)) # Arg option and its value not counted as positional param",
            """
            if [[ "${COMP_WORDS[i+1]}" == "=" ]]; then
                    ((result-=3))
                  else
                    ((result-=2))
                  fi
            """.stripTrailing());
    Map<String, String> functionToCommand = new HashMap<>();
    collect("_picocli_" + sanitize(programName), commandLine, functionToCommand);
    return CompletionScope.functions("${COMP_WORDS[@]}", programName)
        + """
        _streamx_complete_list() {
          local word="$1" candidate
          shift
          if [[ "$word" != *,* ]]; then
            _streamx_complete_scoped "$@"
            return
          fi
          # Bash replaces the entire word, including the items before the last comma.
          local selected="${word%,*}"
          _streamx_complete_scoped "$@" --exclude="$selected" | while IFS= read -r candidate; do
            printf '%s,%s\\n' "$selected" "$candidate"
          done
        }

        """
        + rewriteCompletions(picocliOutput, functionToCommand);
  }

  private static void collect(
      String functionPrefix, CommandLine commandLine, Map<String, String> sink) {
    CommandSpec spec = commandLine.getCommandSpec();
    for (PositionalParamSpec param : spec.positionalParameters()) {
      String completionCmd = mapCandidatesToCommand(param.completionCandidates());
      if (completionCmd != null) {
        String helper = ",".equals(param.splitRegex())
            ? "_streamx_complete_list \"$curr_word\"" : "_streamx_complete_scoped";
        sink.put(functionPrefix, helper + " " + completionCmd);
        break;
      }
    }
    for (Map.Entry<String, CommandLine> entry : commandLine.getSubcommands().entrySet()) {
      if (entry.getValue().getCommandSpec().usageMessage().hidden()) {
        continue;
      }
      String childFunction = functionPrefix + "_" + sanitize(entry.getKey());
      collect(childFunction, entry.getValue(), sink);
    }
  }

  private static String mapCandidatesToCommand(Iterable<String> candidates) {
    if (candidates instanceof ClusterIdCompletionCandidates clusters) {
      return CompletionScope.clusterCommand(clusters);
    }
    if (candidates instanceof StagedDomainCompletionCandidates) {
      return "__complete-domains --staged " + CompletionScope.value("--org") + " "
          + CompletionScope.value("--project");
    }
    if (candidates instanceof DomainCompletionCandidates) {
      return "__complete-domains " + CompletionScope.value("--org") + " "
          + CompletionScope.value("--project");
    }
    if (candidates instanceof RegisteredTemplateIdCompletionCandidates) {
      return "__complete-registered-template-ids";
    }
    if (candidates instanceof NonDefaultTemplateIdCompletionCandidates) {
      return "__complete-non-default-template-ids";
    }
    if (candidates instanceof TemplateIdCompletionCandidates) {
      return "__complete-template-ids";
    }
    if (candidates instanceof SettingsSetKeyCompletionCandidates) {
      return "__complete-settings-set-keys";
    }
    if (candidates instanceof SettingsKeyCompletionCandidates) {
      return "__complete-settings-keys";
    }
    return null;
  }

  private static String rewriteCompletions(
      String script, Map<String, String> functionToCommand) {
    String[] lines = script.split("\n", -1);
    String currentFunction = null;
    for (int i = 0; i < lines.length; i++) {
      String line = lines[i];
      if (line.contains("COMPREPLY=") && line.contains("${orgId_option_args[@]}")) {
        lines[i] = "      COMPREPLY=( $(compgen -W \"$(_streamx_complete_scoped "
            + "__complete-org-ids 2>/dev/null)\" -- \"${curr_word}\") )";
      } else if (line.trim().startsWith("local clusterId_option_args=")) {
        lines[i] = """
              # Bash can split --clusters=value into separate words at the equals sign.
              local cluster_option_prefix=""
              if [[ "$curr_word" == --clusters=* ]]; then
                # Readline replaces only the value when '=' is a word break, even in Bash 3.
                [[ "$COMP_WORDBREAKS" == *=* ]] || cluster_option_prefix="--clusters="
                curr_word="${curr_word#*=}"
                prev_word="--clusters"
              elif [[ "$prev_word" == = && "${COMP_WORDS[COMP_CWORD-2]}" == --clusters ]]; then
                prev_word="--clusters"
              elif [[ "$prev_word" == --clusters && "$curr_word" == = ]]; then
                curr_word=""
              fi
            """.stripTrailing();
      } else if (line.contains("COMPREPLY=") && line.contains("${clusterId_option_args[@]}")) {
        lines[i] = "      compopt -o nospace 2>/dev/null || :\n"
            + "      COMPREPLY=( $(compgen -W \"$(_streamx_complete_list \"$curr_word\" "
            + "__complete-cluster-ids " + CompletionScope.value("--org")
            + " 2>/dev/null)\" -- \"${curr_word}\") )\n"
            + "      COMPREPLY=( \"${COMPREPLY[@]/#/$cluster_option_prefix}\" )";
      } else if (line.contains("COMPREPLY=") && line.contains("${projectId_option_args[@]}")) {
        lines[i] = "      COMPREPLY=( $(compgen -W \"$(_streamx_complete_scoped "
            + "__complete-project-ids " + CompletionScope.value("--org")
            + " 2>/dev/null)\" -- \"${curr_word}\") )";
      }
      String openedFunction = parseFunctionDeclaration(line);
      if (openedFunction != null) {
        currentFunction = openedFunction;
        continue;
      }
      if (currentFunction == null) {
        continue;
      }
      if (currentFunction.endsWith("_project_clusters_set")
          && line.trim().equals("if [[ \"${curr_word}\" == -* ]]; then")) {
        lines[i] = """
              # --clear and the list of cluster IDs are mutually exclusive.
              local clear_selected=false index word
              for ((index=1; index<COMP_CWORD; index++)); do
                word="${COMP_WORDS[index]}"
                if [[ "$arg_opts" == *"'$word'"* ]]; then
                  ((index+=1))
                  [[ "${COMP_WORDS[index]}" == = ]] && ((index+=1))
                elif [[ "$word" == --clear ]]; then
                  clear_selected=true
                  break
                fi
              done
              if [[ "$curr_word" == -* ]]; then
                if [[ "$clear_selected" == true ]] ||
                    (( $(currentPositionalIndex "set" "$arg_opts" "$flag_opts") > 0 )); then
                  flag_opts="${flag_opts//"'--clear'"/}"
                fi
              elif [[ "$clear_selected" == true ]]; then
                return
              fi
            """ + line;
      }
      String completionCmd = functionToCommand.get(currentFunction);
      if (completionCmd == null) {
        continue;
      }
      if (line.trim().startsWith("positionals=$( compReplyArray ")) {
        String options = completionCmd.startsWith("_streamx_complete_list ")
            ? "      compopt -o nospace 2>/dev/null || :\n" : "";
        lines[i] = options + "      positionals=\"$("
            + completionCmd + " 2>/dev/null)\"";
      }
    }
    return String.join("\n", lines);
  }

  private static String parseFunctionDeclaration(String line) {
    String trimmed = line.trim();
    if (!trimmed.startsWith("function _picocli_")) {
      return null;
    }
    int parenIdx = trimmed.indexOf('(');
    if (parenIdx < 0) {
      return null;
    }
    return trimmed.substring("function ".length(), parenIdx);
  }

  private static String sanitize(String name) {
    return name.replace("-", "");
  }
}
