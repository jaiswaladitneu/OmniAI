package com.omniai.api;
import akka.http.javadsl.model.StatusCodes;

import akka.actor.typed.ActorRef;
import akka.actor.typed.ActorSystem;
import akka.actor.typed.javadsl.AskPattern;

import akka.http.javadsl.server.AllDirectives;
import akka.http.javadsl.server.Route;
import akka.http.javadsl.marshallers.jackson.Jackson;

import com.omniai.actors.CoordinatorActor;
import com.omniai.actors.MetricsActor;

import java.time.Duration;
import java.util.concurrent.CompletionStage;

public class MetricsRoutes extends AllDirectives {

    private final ActorSystem<?> system;

    private final ActorRef<CoordinatorActor.Command>
        coordinator;

    public MetricsRoutes(
        ActorSystem<?> system,
        ActorRef<CoordinatorActor.Command> coordinator
    ) {
        this.system = system;
        this.coordinator = coordinator;
    }

    public Route routes() {

        return pathPrefix("api", () ->
            pathPrefix("v1", () ->
                path("metrics", () ->
                    get(this::handleMetrics)
                )
            )
        );
    }

    private Route handleMetrics() {

        CompletionStage<MetricsActor.MetricsSnapshot>
            result = AskPattern.ask(
                coordinator,
                CoordinatorActor.GetMetrics::new,
                Duration.ofSeconds(5),
                system.scheduler()
            );

        return onSuccess(
            result,
            snapshot -> complete(
                StatusCodes.OK,
                snapshot,
                Jackson.marshaller()
            )
        );
    }
}