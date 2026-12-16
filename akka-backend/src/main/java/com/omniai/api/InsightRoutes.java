package com.omniai.api;

import akka.actor.typed.ActorRef;
import akka.actor.typed.ActorSystem;
import akka.actor.typed.javadsl.AskPattern;
import akka.http.javadsl.model.ContentTypes;
import akka.http.javadsl.model.HttpEntities;
import akka.http.javadsl.model.StatusCodes;
import akka.http.javadsl.server.AllDirectives;
import akka.http.javadsl.server.Route;
import akka.http.javadsl.unmarshalling.Unmarshaller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import com.omniai.actors.CoordinatorActor;

import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.CompletionStage;

/**
 * POST /api/v1/insights  {datasetName, statistics, question}
 * Akka builds the prompt from the statistics and runs it through the gate.
 */
public class InsightRoutes extends AllDirectives {

    private static final int MAX_QUESTION_CHARS = 1000;
    private static final int MAX_BODY_CHARS = 100_000;

    private final ActorSystem<?> system;
    private final ActorRef<CoordinatorActor.Command> coordinator;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public InsightRoutes(
        ActorSystem<?> system,
        ActorRef<CoordinatorActor.Command> coordinator
    ) {
        this.system = system;
        this.coordinator = coordinator;
    }

    public Route routes() {
        return pathPrefix("api", () ->
            pathPrefix("v1", () ->
                path("insights", () ->
                    post(() -> entity(Unmarshaller.entityToString(), this::handle))
                )
            )
        );
    }

    private Route handle(String body) {
        JsonNode json;
        try {
            if (body.length() > MAX_BODY_CHARS) throw new IllegalArgumentException();
            json = objectMapper.readTree(body);
        } catch (Exception error) {
            return error(400, "Invalid JSON body");
        }

        String datasetName = json.path("datasetName").asText("dataset").trim();
        String question = json.path("question").asText("").trim();
        JsonNode statistics = json.path("statistics");

        if (question.isEmpty() || question.length() > MAX_QUESTION_CHARS
            || !statistics.isObject()) {
            return error(400, "question (1-1000 chars) and statistics (object) are required");
        }

        CompletionStage<CoordinatorActor.InsightReply> reply = AskPattern.ask(
            coordinator,
            replyTo -> new CoordinatorActor.InsightRequest(
                UUID.randomUUID().toString(), datasetName, statistics, question, replyTo
            ),
            Duration.ofSeconds(210),
            system.scheduler()
        );

        return onSuccess(reply, result -> {
            if (!result.success()) {
                return error(result.statusCode(), result.error());
            }
            ObjectNode out = objectMapper.createObjectNode()
                .put("answer", result.answer())
                .put("latencyMs", result.latencyMs());
            return complete(StatusCodes.OK,
                HttpEntities.create(ContentTypes.APPLICATION_JSON, out.toString()));
        });
    }

    private Route error(int status, String message) {
        ObjectNode out = objectMapper.createObjectNode().put("error", message);
        return complete(StatusCodes.get(status),
            HttpEntities.create(ContentTypes.APPLICATION_JSON, out.toString()));
    }
}
