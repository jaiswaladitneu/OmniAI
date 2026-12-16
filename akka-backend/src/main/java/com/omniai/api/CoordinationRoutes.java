package com.omniai.api;

import akka.actor.typed.ActorRef;
import akka.actor.typed.ActorSystem;
import akka.actor.typed.javadsl.AskPattern;
import akka.http.javadsl.model.ContentTypes;
import akka.http.javadsl.model.HttpEntities;
import akka.http.javadsl.model.StatusCodes;
import akka.http.javadsl.server.AllDirectives;
import akka.http.javadsl.server.Route;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import com.omniai.actors.BenchmarkCoordinatorActor;
import com.omniai.actors.CoordinatorActor;
import com.omniai.actors.InferenceGateActor;
import com.omniai.models.BenchmarkModels.BenchmarkExperiment;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletionStage;

/**
 * GET /api/v1/coordination: a live view of what Akka is coordinating
 * (gate leases and queue, chat sessions, the running benchmark).
 */
public class CoordinationRoutes extends AllDirectives {

    private static final Duration TIMEOUT = Duration.ofSeconds(5);

    private final ActorSystem<?> system;
    private final ActorRef<CoordinatorActor.Command> coordinator;
    private final ActorRef<InferenceGateActor.Command> gate;
    private final ActorRef<BenchmarkCoordinatorActor.Command> benchmarks;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public CoordinationRoutes(
        ActorSystem<?> system,
        ActorRef<CoordinatorActor.Command> coordinator,
        ActorRef<InferenceGateActor.Command> gate,
        ActorRef<BenchmarkCoordinatorActor.Command> benchmarks
    ) {
        this.system = system;
        this.coordinator = coordinator;
        this.gate = gate;
        this.benchmarks = benchmarks;
    }

    public Route routes() {
        return pathPrefix("api", () ->
            pathPrefix("v1", () ->
                path("coordination", () ->
                    get(this::status)
                )
            )
        );
    }

    private Route status() {
        CompletionStage<InferenceGateActor.Status> gateStatus = AskPattern.ask(
            gate, InferenceGateActor.GetStatus::new, TIMEOUT, system.scheduler());
        CompletionStage<CoordinatorActor.Status> chatStatus = AskPattern.ask(
            coordinator, CoordinatorActor.GetStatus::new, TIMEOUT, system.scheduler());
        CompletionStage<List<BenchmarkExperiment>> experiments = AskPattern.ask(
            benchmarks, BenchmarkCoordinatorActor.ListBenchmarks::new, TIMEOUT, system.scheduler());

        CompletionStage<String> combined = gateStatus
            .thenCombine(chatStatus, (g, c) -> new Object[] {g, c})
            .thenCombine(experiments, (gc, list) -> {
                ObjectNode body = objectMapper.createObjectNode();
                body.set("gate", objectMapper.valueToTree(gc[0]));
                body.set("chat", objectMapper.valueToTree(gc[1]));
                BenchmarkExperiment running = list.stream()
                    .filter(e -> "running".equals(e.status()))
                    .findFirst().orElse(null);
                body.set("runningBenchmark", running == null
                    ? null : objectMapper.valueToTree(running.progress()));
                body.put("benchmarksStored", list.size());
                return body.toString();
            });

        return onSuccess(combined, json -> complete(
            StatusCodes.OK,
            HttpEntities.create(ContentTypes.APPLICATION_JSON, json)
        ));
    }
}
