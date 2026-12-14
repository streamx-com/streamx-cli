package com.streamx.cli.framework;

public final class InteractiveConfirmation {

  private InteractiveConfirmation() {
  }

  public static void requireYes(String prompt, String cancellationMessage) {
    String answer = InteractivePicker.pick(prompt, null);
    if (!"y".equalsIgnoreCase(answer) && !"yes".equalsIgnoreCase(answer)) {
      throw new CliException(cancellationMessage);
    }
  }
}
