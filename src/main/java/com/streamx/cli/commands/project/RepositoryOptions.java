package com.streamx.cli.commands.project;

import static com.streamx.cli.i18n.MessageProvider.msg;

import com.streamx.cli.framework.CliException;
import com.streamx.cli.platform.ProjectsApi.RepositorySettings;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import picocli.CommandLine;

public class RepositoryOptions {

  @CommandLine.Option(
      names = "--repository-uri",
      required = true,
      paramLabel = "<uri>",
      description = "Git repository URI to connect to the project"
  )
  public String uri;

  @CommandLine.Option(
      names = "--repository-branch",
      required = true,
      paramLabel = "<branch>",
      description = "Git branch the platform deploys from"
  )
  public String branch;

  @CommandLine.Option(
      names = "--ssh-private-key",
      paramLabel = "<file>",
      description = "SSH private key file for private repositories"
  )
  public Path sshPrivateKey;

  public RepositorySettings settings() {
    return new RepositorySettings(uri, branch, readKeyBase64());
  }

  private String readKeyBase64() {
    if (sshPrivateKey == null) {
      return null;
    }
    try {
      return Base64.getEncoder().encodeToString(Files.readAllBytes(sshPrivateKey));
    } catch (IOException e) {
      throw new CliException(
          msg.projectSshKeyFileUnreadable(sshPrivateKey.toString(), e.getMessage()), e);
    }
  }
}
