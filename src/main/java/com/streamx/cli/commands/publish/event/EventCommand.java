package com.streamx.cli.commands.publish.event;

import static com.streamx.cli.i18n.MessageProvider.msg;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.streamx.cli.commands.publish.EventTemplateProcessor;
import com.streamx.cli.commands.settings.eventtemplates.TemplateIdCompletionCandidates;
import com.streamx.cli.framework.AbstractCommand;
import com.streamx.cli.framework.CliException;
import com.streamx.cli.framework.CommandResult;
import com.streamx.cli.ingestion.CloudEventsSerde;
import com.streamx.cli.ingestion.IngestionClientConfig;
import com.streamx.cli.ingestion.IngestionClientPicocliOptions;
import com.streamx.cli.ingestion.StreamxClientFactory;
import com.streamx.clients.ingestion.StreamxClient;
import com.streamx.clients.ingestion.exceptions.StreamxClientException;
import com.streamx.clients.ingestion.publisher.Publisher;
import io.cloudevents.CloudEvent;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import picocli.CommandLine;
import picocli.CommandLine.Command;

@Command(name = "event",
    header = "Publish a single event",
    footer = {
        "",
        "Examples:",
        "  streamx publish event page.published ./article.html",
        "  streamx publish event asset.published ./photo.png my.asset.key",
        "  streamx publish event my.custom ./data.json -u https://ingest.example.com",
        "",
        "Run `streamx settings event-templates list` to see available template IDs."
    })
public class EventCommand extends AbstractCommand<EventCommandResult> {

  private static final String RESULT_FILE_NAME = "publish-event-result.json";
  private static final DateTimeFormatter DATE_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd");

  @CommandLine.ArgGroup(
      exclusive = false,
      heading = IngestionClientPicocliOptions.HEADING,
      order = 1
  )
  IngestionClientPicocliOptions ingestionOptions = new IngestionClientPicocliOptions();

  @CommandLine.Parameters(
      index = "0",
      description = {
          "Template ID (the template to use for this event).",
          "Resolved from the context's event-templates folder and the shared "
              + "<streamx-home>/default-event-templates (~/.streamx by default).",
          "Run `streamx settings event-templates list` to see all available templates."
      },
      completionCandidates = TemplateIdCompletionCandidates.class
  )
  public String templateId;

  @CommandLine.Parameters(
      index = "1",
      description = "Payload path"
  )
  public String eventPayloadPath;

  @CommandLine.Parameters(
      index = "2",
      description = {"Event subject", "  Default: template subject (the subject placeholder"
          + " uses the payload path)"},
      arity = "0..1"
  )
  public String eventSubject;

  @Override
  public String getTextOutput(CommandResult<EventCommandResult> result) {
    return msg.publishEventSucceed(result.getData().subject(), result.getData().templatePath());
  }

  @Override
  public CommandResult<EventCommandResult> runCommand() {
    PayloadPathValidator.validate(eventPayloadPath);

    if (isVerbose()) {
      System.err.println(msg.runningPublishEventCommand());
      System.err.println(msg.resolvingStreamxClientConfig());
    }

    IngestionClientConfig ingestionClientConfig = ingestionOptions.getIngestionClientConfig();

    if (isVerbose()) {
      System.err.println(msg.initializingStreamxClient());
      System.err.println(IngestionClientConfig.prettyPrint(ingestionClientConfig));
    }

    EventTemplateLoader templateLoader = new EventTemplateLoader();
    EventTemplateLoader.TemplateDescriptor templateDescriptor = templateLoader.load(templateId);
    Path payloadPath = Path.of(eventPayloadPath);

    EventTemplateProcessor templateProcessor =
        new EventTemplateProcessor(templateDescriptor.template(), payloadPath, eventSubject);
    CloudEvent cloudEvent = templateProcessor.toCloudEvent();

    try (StreamxClient streamxClient = StreamxClientFactory.create(ingestionClientConfig)) {
      try {
        EventCommandResult result = new EventCommandResult(
            null,
            cloudEvent.getSubject(),
            templateDescriptor.templatePath(),
            templateDescriptor.template(),
            CloudEventsSerde.toJson(cloudEvent)
        );

        Publisher publisher = streamxClient.newPublisher();
        publisher.send(cloudEvent);

        return new CommandResult<>(result);
      } catch (Exception e) {
        EventCommandResult errorDetails = new EventCommandResult(
            e.getMessage(),
            cloudEvent.getSubject(),
            templateDescriptor.templatePath(),
            templateDescriptor.template(),
            CloudEventsSerde.toJson(cloudEvent)
        );

        String errorDetailsPath = writeErrorDetailsToTempFile(errorDetails);

        throw new CliException(msg.publishEventFailed(e.getMessage(), errorDetailsPath), e);
      }
    } catch (StreamxClientException e) {
      throw new CliException(msg.unableToCreateStreamxClient(ingestionClientConfig.url()), e);
    }
  }

  private String writeErrorDetailsToTempFile(EventCommandResult result) {
    try {
      String prefix = "streamx-cli-" + LocalDate.now().format(DATE_FORMAT) + "-";
      Path tempDir = Files.createTempDirectory(prefix);
      Path resultFile = tempDir.resolve(RESULT_FILE_NAME);

      ObjectMapper mapper = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);
      mapper.writeValue(resultFile.toFile(), result);

      return resultFile.toAbsolutePath().toString();
    } catch (IOException e) {
      throw new CliException(msg.failedToSavePublishEventErrorDetails(e.getMessage()), e);
    }
  }
}
