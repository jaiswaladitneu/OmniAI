package com.omniai.api;
import akka.stream.javadsl.FramingTruncation;
// Import Akka actor components
import akka.actor.typed.ActorRef;
import akka.actor.typed.ActorSystem;
import akka.actor.typed.javadsl.AskPattern;

// Import Akka HTTP components
import akka.http.javadsl.model.ContentTypes;
import akka.http.javadsl.model.HttpEntities;
import akka.http.javadsl.model.StatusCodes;

// Import routing components
import akka.http.javadsl.server.AllDirectives;
import akka.http.javadsl.server.Route;
import akka.http.javadsl.unmarshalling.Unmarshaller;

// Import Akka Streams components
import akka.stream.javadsl.Source;
import akka.stream.javadsl.Framing;
import akka.stream.javadsl.FramingTruncation;
import akka.stream.javadsl.JavaFlowSupport;

// Import Akka binary data representation
import akka.util.ByteString;
import akka.NotUsed;

// Import JSON processing components
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

// Import application actors
import com.omniai.actors.CoordinatorActor;
import com.omniai.actors.InferenceActor;

// Import Java utility classes
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.atomic.AtomicBoolean;


public class ChatRoutes extends AllDirectives {

    // Reference to the Akka Actor System
    private final ActorSystem<?> system;

    // Reference to the Coordinator Actor
    private final ActorRef<CoordinatorActor.Command>
            coordinator;

    // JSON parser for inspecting streaming events
    private final ObjectMapper objectMapper =
        new ObjectMapper();

    // Constructor
    public ChatRoutes(
            ActorSystem<?> system,
            ActorRef<CoordinatorActor.Command> coordinator
    ) {

        // Store actor system reference
        this.system = system;

        // Store coordinator reference
        this.coordinator = coordinator;
    }

    // Define all chat API endpoints
    public Route routes() {

        return pathPrefix("api", () ->
            pathPrefix("v1", () ->
                pathPrefix("chat", () ->
                    concat(

                        // POST /api/v1/chat
                        pathEnd(() ->
                            post(() ->
                                entity(
                                    Unmarshaller.entityToString(),
                                    this::handleChat
                                )
                            )
                        ),

                        // POST /api/v1/chat/stream
                        path("stream", () ->
                            post(() ->
                                entity(
                                    Unmarshaller.entityToString(),
                                    this::handleStreamingChat
                                )
                            )
                        )
                    )
                )
            )
        );
    }

    // Existing non-streaming request handler
    private Route handleChat(String requestBody) {

        // Generate a unique request ID
        String requestId = UUID.randomUUID().toString();

        // Send the request to the Coordinator Actor
        CompletionStage<InferenceActor.Result> result =
            AskPattern.ask(
                coordinator,
                replyTo ->
                    new CoordinatorActor.GenerateResponse(
                        requestId,
                        requestBody,
                        replyTo
                    ),

                // Maximum waiting time
                Duration.ofSeconds(210),

                // Akka scheduler
                system.scheduler()
            );

        // Process the asynchronous actor response
        return onSuccess(result, response -> {

            // Check whether inference succeeded
            if (response instanceof
                InferenceActor.InferenceSuccess success) {

                // Return the complete JSON response
                return complete(
                    StatusCodes.OK,
                    HttpEntities.create(
                        ContentTypes.APPLICATION_JSON,
                        success.responseBody()
                    )
                );
            }

            // Return an error if inference failed
            return complete(
                StatusCodes.BAD_GATEWAY,
                HttpEntities.create(
                    ContentTypes.APPLICATION_JSON,
                    """
                    {
                      "error": "Inference failed"
                    }
                    """
                )
            );
        });
    }

    // NEW: Streaming request handler
    private Route handleStreamingChat(
        String requestBody
    ) {

        // Generate a unique streaming request ID
        String requestId = UUID.randomUUID().toString();

        // Send streaming request to Coordinator Actor
        CompletionStage<InferenceActor.Result> result =
            AskPattern.ask(
                coordinator,
                replyTo ->
                    new CoordinatorActor
                        .GenerateStreamingResponse(
                            requestId,
                            requestBody,
                            replyTo
                        ),

                // Wait for stream initialization
                Duration.ofSeconds(210),

                // Provide the Akka scheduler
                system.scheduler()
            );

        // Process the streaming initialization result
        return onSuccess(result, response -> {

            // Check whether streaming initialized successfully
            if (response instanceof
                InferenceActor.StreamingSuccess success) {

                // Track whether a final done event arrives
                AtomicBoolean doneReceived =
                    new AtomicBoolean(false);

                // Track whether an error event arrives
                AtomicBoolean errorReceived =
                    new AtomicBoolean(false);

                // Convert Java Flow Publisher into Akka Source
                Source<ByteString, NotUsed> source =
                    JavaFlowSupport.Source
                        .fromPublisher(success.publisher())

                        // Convert groups of ByteBuffers
                        // into Akka ByteString objects
                        .map(buffers -> {

                            ByteString bytes =
                                ByteString.fromString("");

                            // Process each received buffer
                            for (var buffer : buffers) {

                                bytes = bytes.concat(
                                    ByteString.fromByteBuffer(
                                        buffer
                                    )
                                );
                            }

                            return bytes;
                        })

                        // Fail if no data arrives for 180 seconds
                        .idleTimeout(
                            Duration.ofSeconds(180)
                        )

                        // Reconstruct complete NDJSON lines
                        .via(
                            Framing.delimiter(
                                ByteString.fromString("\n"),

                                // Maximum JSON line size: 1 MB
                                1024 * 1024,

                                // Reject incomplete final JSON lines
                                FramingTruncation.DISALLOW
                            )
                        )

                        // Ignore empty lines
                        .filter(line ->
                            !line.utf8String().isBlank()
                        )

                        // Inspect each complete JSON event
                        .map(line -> {

                            // Parse the NDJSON object
                            JsonNode event =
                                objectMapper.readTree(
                                    line.utf8String()
                                );

                            // Retrieve the event type
                            String type =
                                event.path("type").asText();

                            // Detect successful inference completion
                            if ("done".equals(type)) {
                                doneReceived.set(true);
                            }

                            // Detect inference errors
                            if ("error".equals(type)) {
                                errorReceived.set(true);
                            }

                            // Restore newline removed by framing
                            return line.concat(
                                ByteString.fromString("\n")
                            );
                        })

                        // Observe stream termination
                        .watchTermination(
                            (materialized, completion) -> {

                                // Execute when streaming terminates
                                completion.whenComplete(
                                    (done, error) -> {

                                        // Success requires a done event
                                        // and no detected errors
                                        boolean successful =
                                            error == null
                                            && doneReceived.get()
                                            && !errorReceived.get();

                                        // Notify Inference Actor
                                        success.inferenceActor()
                                            .tell(
                                                new InferenceActor
                                                    .StreamFinished(
                                                        success.requestId(),
                                                        success.startTime(),
                                                        successful
                                                    )
                                            );
                                    }
                                );

                                return materialized;
                            }
                        );

                // Create a streaming HTTP response
                return complete(
                    StatusCodes.OK,
                    HttpEntities.createChunked(

                        // UTF-8 streaming content
                        ContentTypes.TEXT_PLAIN_UTF8,

                        // Forward data progressively
                        source
                    )
                );
            }

            // Handle streaming initialization failure
            return complete(
                StatusCodes.BAD_GATEWAY,
                HttpEntities.create(
                    ContentTypes.APPLICATION_JSON,
                    """
                    {
                      "error": "Streaming inference failed"
                    }
                    """
                )
            );
        });
    }
}