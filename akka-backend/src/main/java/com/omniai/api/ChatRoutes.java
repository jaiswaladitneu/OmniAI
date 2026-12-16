package com.omniai.api;

import akka.NotUsed;
import akka.actor.typed.ActorRef;
import akka.actor.typed.ActorSystem;
import akka.actor.typed.javadsl.AskPattern;
import akka.http.javadsl.model.ContentTypes;
import akka.http.javadsl.model.HttpEntities;
import akka.http.javadsl.model.StatusCode;
import akka.http.javadsl.model.StatusCodes;
import akka.http.javadsl.server.AllDirectives;
import akka.http.javadsl.server.PathMatchers;
import akka.http.javadsl.server.Route;
import akka.http.javadsl.unmarshalling.Unmarshaller;
import akka.stream.javadsl.Framing;
import akka.stream.javadsl.FramingTruncation;
import akka.stream.javadsl.JavaFlowSupport;
import akka.stream.javadsl.Source;
import akka.util.ByteString;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import com.omniai.actors.ConversationActor;
import com.omniai.actors.CoordinatorActor;
import com.omniai.actors.InferenceActor;

import java.time.Duration;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Pattern;

/**
 * Chat API. The client sends a session id and only the newest user
 * message; the session's ConversationActor supplies the history.
 *
 *   POST   /api/v1/chat                       non-streaming reply
 *   POST   /api/v1/chat/stream                NDJSON streaming reply
 *   GET    /api/v1/chat/sessions/{sessionId}  history held by Akka
 *   DELETE /api/v1/chat/sessions/{sessionId}  clear history
 */
public class ChatRoutes extends AllDirectives {

    private static final Duration ASK_TIMEOUT = Duration.ofSeconds(210);

    // Session ids become part of an actor name: keep them URL-safe
    private static final Pattern SESSION_ID =
        Pattern.compile("[A-Za-z0-9-]{1,64}");

    private static final Set<String> QUANTIZATIONS =
        Set.of("FP16", "INT8", "INT4");

    private static final int MAX_MESSAGE_CHARS = 8000;

    private final ActorSystem<?> system;
    private final ActorRef<CoordinatorActor.Command> coordinator;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public ChatRoutes(
        ActorSystem<?> system,
        ActorRef<CoordinatorActor.Command> coordinator
    ) {
        this.system = system;
        this.coordinator = coordinator;
    }

    public Route routes() {
        return pathPrefix("api", () ->
            pathPrefix("v1", () ->
                pathPrefix("chat", () ->
                    concat(
                        pathEnd(() ->
                            post(() ->
                                entity(
                                    Unmarshaller.entityToString(),
                                    body -> handleChat(body, false)
                                )
                            )
                        ),
                        path("stream", () ->
                            post(() ->
                                entity(
                                    Unmarshaller.entityToString(),
                                    body -> handleChat(body, true)
                                )
                            )
                        ),
                        pathPrefix("sessions", () ->
                            path(PathMatchers.segment(), sessionId ->
                                concat(
                                    get(() -> handleGetSession(sessionId)),
                                    delete(() -> handleResetSession(sessionId))
                                )
                            )
                        )
                    )
                )
            )
        );
    }

    // Parsed and validated chat request
    private record ParsedRequest(
        String sessionId,
        String message,
        String quantization,
        double temperature,
        int maxTokens
    ) {}

    private ParsedRequest parse(String body) {
        try {
            JsonNode json = objectMapper.readTree(body);

            String sessionId = json.path("sessionId").asText("");
            String message = json.path("message").asText("").trim();
            String quantization = json.path("quantization").asText("INT4");
            double temperature = json.path("temperature").asDouble(0.3);
            int maxTokens = json.path("max_tokens").asInt(1024);

            if (!SESSION_ID.matcher(sessionId).matches()
                || message.isEmpty()
                || message.length() > MAX_MESSAGE_CHARS
                || !QUANTIZATIONS.contains(quantization)
                || !Double.isFinite(temperature)
                || temperature < 0 || temperature > 1
                || maxTokens < 1 || maxTokens > 4096) {
                return null;
            }

            return new ParsedRequest(
                sessionId, message, quantization, temperature, maxTokens
            );
        } catch (Exception error) {
            return null;
        }
    }

    private Route handleChat(String body, boolean streaming) {

        ParsedRequest request = parse(body);
        if (request == null) {
            return errorResponse(
                StatusCodes.BAD_REQUEST,
                "Invalid chat request: sessionId, message, quantization, "
                    + "temperature (0-1) and max_tokens (1-4096) are checked"
            );
        }

        String requestId = UUID.randomUUID().toString();

        CompletionStage<InferenceActor.Result> result = AskPattern.ask(
            coordinator,
            replyTo -> new CoordinatorActor.ChatMessage(
                request.sessionId(),
                requestId,
                request.message(),
                request.quantization(),
                request.temperature(),
                request.maxTokens(),
                streaming,
                replyTo
            ),
            ASK_TIMEOUT,
            system.scheduler()
        );

        return onSuccess(result, response -> {

            if (response instanceof InferenceActor.InferenceSuccess success) {
                return complete(
                    StatusCodes.OK,
                    HttpEntities.create(
                        ContentTypes.APPLICATION_JSON,
                        success.responseBody()
                    )
                );
            }

            if (response instanceof InferenceActor.StreamingSuccess success) {
                return complete(
                    StatusCodes.OK,
                    HttpEntities.createChunked(
                        ContentTypes.TEXT_PLAIN_UTF8,
                        relayStream(success)
                    )
                );
            }

            if (response instanceof ConversationActor.Rejected rejected) {
                return errorResponse(
                    StatusCodes.get(rejected.statusCode()),
                    rejected.error()
                );
            }

            return errorResponse(
                StatusCodes.BAD_GATEWAY,
                streaming ? "Streaming inference failed" : "Inference failed"
            );
        });
    }

    // Relay the Python NDJSON stream and report the outcome to Akka
    private Source<ByteString, NotUsed> relayStream(
        InferenceActor.StreamingSuccess success
    ) {
        AtomicBoolean doneReceived = new AtomicBoolean(false);
        AtomicBoolean errorReceived = new AtomicBoolean(false);
        AtomicReference<String> assistantContent = new AtomicReference<>();

        return JavaFlowSupport.Source
            .fromPublisher(success.publisher())
            .map(buffers -> {
                ByteString bytes = ByteString.emptyByteString();
                for (var buffer : buffers) {
                    bytes = bytes.concat(ByteString.fromByteBuffer(buffer));
                }
                return bytes;
            })
            .idleTimeout(Duration.ofSeconds(180))
            .via(Framing.delimiter(
                ByteString.fromString("\n"),
                1024 * 1024,
                FramingTruncation.DISALLOW
            ))
            .filter(line -> !line.utf8String().isBlank())
            .map(line -> {
                JsonNode event = objectMapper.readTree(line.utf8String());
                String type = event.path("type").asText();
                if ("done".equals(type)) {
                    doneReceived.set(true);
                    JsonNode content = event.path("message").path("content");
                    if (content.isTextual()) {
                        assistantContent.set(content.asText());
                    }
                }
                if ("error".equals(type)) {
                    errorReceived.set(true);
                }
                return line.concat(ByteString.fromString("\n"));
            })
            .watchTermination((materialized, completion) -> {
                completion.whenComplete((done, error) -> {
                    boolean successful = error == null
                        && doneReceived.get()
                        && !errorReceived.get();
                    success.completionTarget().tell(
                        new InferenceActor.StreamFinished(
                            success.requestId(),
                            success.startTime(),
                            successful,
                            assistantContent.get()
                        )
                    );
                });
                return materialized;
            });
    }

    private Route handleGetSession(String sessionId) {
        if (!SESSION_ID.matcher(sessionId).matches()) {
            return errorResponse(StatusCodes.BAD_REQUEST, "Invalid session id");
        }

        CompletionStage<ConversationActor.History> result = AskPattern.ask(
            coordinator,
            replyTo -> new CoordinatorActor.GetSession(sessionId, replyTo),
            Duration.ofSeconds(5),
            system.scheduler()
        );

        return onSuccess(result, history -> {
            try {
                return complete(
                    StatusCodes.OK,
                    HttpEntities.create(
                        ContentTypes.APPLICATION_JSON,
                        objectMapper.writeValueAsString(history)
                    )
                );
            } catch (Exception error) {
                return errorResponse(
                    StatusCodes.INTERNAL_SERVER_ERROR,
                    "Cannot serialize session"
                );
            }
        });
    }

    private Route handleResetSession(String sessionId) {
        if (!SESSION_ID.matcher(sessionId).matches()) {
            return errorResponse(StatusCodes.BAD_REQUEST, "Invalid session id");
        }

        CompletionStage<Boolean> result = AskPattern.ask(
            coordinator,
            replyTo -> new CoordinatorActor.ResetSession(sessionId, replyTo),
            Duration.ofSeconds(5),
            system.scheduler()
        );

        return onSuccess(result, cleared -> cleared
            ? complete(StatusCodes.NO_CONTENT)
            : errorResponse(
                StatusCodes.CONFLICT,
                "Cannot clear a session while a response is being generated"
            )
        );
    }

    private Route errorResponse(StatusCode status, String message) {
        ObjectNode body = objectMapper.createObjectNode().put("error", message);
        return complete(
            status,
            HttpEntities.create(ContentTypes.APPLICATION_JSON, body.toString())
        );
    }
}
