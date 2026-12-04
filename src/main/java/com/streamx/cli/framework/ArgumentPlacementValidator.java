package com.streamx.cli.framework;

import static com.streamx.cli.i18n.MessageProvider.msg;

import java.util.Set;
import picocli.CommandLine;
import picocli.CommandLine.Model.OptionSpec;
import picocli.CommandLine.ParameterException;
import picocli.CommandLine.ParseResult;
import picocli.CommandLine.ScopeType;

public final class ArgumentPlacementValidator {

  private static final Set<String> GLOBAL_OPTIONS = Set.of(
      CommonOptions.CONTEXT_LONG, CommonOptions.STREAMX_HOME_LONG, CommonOptions.VERBOSE_LONG);

  private ArgumentPlacementValidator() {
  }

  public static void validate(ParseResult result) {
    ParseResult last = result;
    while (true) {
      if (last.isUsageHelpRequested() || last.isVersionHelpRequested()) {
        return;
      }
      if (!last.hasSubcommand()) {
        break;
      }
      last = last.subcommand();
    }

    CommandLine command = last.commandSpec().commandLine();
    for (ParseResult parent = result; parent != last; parent = parent.subcommand()) {
      for (OptionSpec option : parent.matchedOptions()) {
        String name = option.longestName();
        if (option.scopeType() == ScopeType.INHERIT || GLOBAL_OPTIONS.contains(name)) {
          continue;
        }
        String message = last.commandSpec().findOption(name) == null
            ? msg.optionOnlyAvailableOnCommand(name, parent.commandSpec().name())
            : msg.moveOptionAfterCommand(name, command.getCommandName());
        throw new ParameterException(command, message);
      }
    }
  }
}
