package com.omniai.api;
import akka.http.javadsl.server.PathMatchers;
import akka.actor.typed.ActorRef;
import akka.actor.typed.ActorSystem;
import akka.actor.typed.javadsl.AskPattern;

import akka.http.javadsl.marshallers.jackson.Jackson;
import akka.http.javadsl.model.StatusCodes;
import akka.http.javadsl.server.AllDirectives;
import akka.http.javadsl.server.Route;

import com.omniai.actors.BenchmarkCoordinatorActor;
import com.omniai.actors.BenchmarkCoordinatorActor.*;
import com.omniai.models.BenchmarkModels.*;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletionStage;

public class BenchmarkRoutes extends AllDirectives {

    private final ActorSystem<?> system;

    private final ActorRef<BenchmarkCoordinatorActor.Command>
        coordinator;

    private final Duration timeout = Duration.ofSeconds(5);

    public BenchmarkRoutes(
        ActorSystem<?> system,
        ActorRef<BenchmarkCoordinatorActor.Command> coordinator
    ) {

        this.system = system;
        this.coordinator = coordinator;
    }

    // Define benchmark REST endpoints
    public Route routes() {

        return pathPrefix("api", () ->
            pathPrefix("v1", () ->
                pathPrefix("benchmarks", () ->

                    concat(

                        // Start or list experiments
                        pathEndOrSingleSlash(() ->
                            concat(

                                post(() ->
                                    entity(
                                        Jackson.unmarshaller(
                                            BenchmarkConfig.class
                                        ),
                                        this::startBenchmark
                                    )
                                ),

                                get(this::listBenchmarks)
                            )
                        ),

                        // Operations on individual experiments
                        pathPrefix(PathMatchers.segment(), benchmarkId ->
                            concat(

                                pathEndOrSingleSlash(() ->
                                    concat(

                                        get(() ->
                                            getBenchmark(benchmarkId)
                                        ),

                                        delete(() ->
                                            deleteBenchmark(benchmarkId)
                                        )
                                    )
                                ),

                                path("cancel", () ->
                                    post(() ->
                                        cancelBenchmark(benchmarkId)
                                    )
                                )
                            )
                        )
                    )
                )
            )
        );
    }

    // Start a new benchmark experiment
    private Route startBenchmark(BenchmarkConfig config) {

        CompletionStage<BenchmarkReply> result =
            AskPattern.ask(
                coordinator,
                replyTo -> new StartBenchmark(
                    config,
                    replyTo
                ),
                timeout,
                system.scheduler()
            );

        return onSuccess(result, reply -> {

            if (reply.success()) {

                return complete(
                    StatusCodes.ACCEPTED,
                    reply.experiment(),
                    Jackson.marshaller()
                );
            }

            var status =
                "Another benchmark is already running"
                    .equals(reply.error())
                    ? StatusCodes.CONFLICT
                    : StatusCodes.BAD_REQUEST;

            return complete(
                status,
                reply,
                Jackson.marshaller()
            );
        });
    }

    // Retrieve all benchmark experiments
    private Route listBenchmarks() {

        CompletionStage<List<BenchmarkExperiment>> result =
            AskPattern.ask(
                coordinator,
                ListBenchmarks::new,
                timeout,
                system.scheduler()
            );

        return onSuccess(result, experiments ->
            complete(
                StatusCodes.OK,
                experiments,
                Jackson.marshaller()
            )
        );
    }

    // Retrieve a specific benchmark experiment
    private Route getBenchmark(String benchmarkId) {

        CompletionStage<BenchmarkReply> result =
            AskPattern.ask(
                coordinator,
                replyTo -> new GetBenchmark(
                    benchmarkId,
                    replyTo
                ),
                timeout,
                system.scheduler()
            );

        return onSuccess(result, reply -> {

            if (reply.success()) {

                return complete(
                    StatusCodes.OK,
                    reply.experiment(),
                    Jackson.marshaller()
                );
            }

            return complete(
                StatusCodes.NOT_FOUND,
                reply,
                Jackson.marshaller()
            );
        });
    }

    // Request cancellation of an active experiment
    private Route cancelBenchmark(String benchmarkId) {

        CompletionStage<BenchmarkReply> result =
            AskPattern.ask(
                coordinator,
                replyTo -> new CancelBenchmark(
                    benchmarkId,
                    replyTo
                ),
                timeout,
                system.scheduler()
            );

        return onSuccess(result, reply ->
            complete(
                reply.success()
                    ? StatusCodes.ACCEPTED
                    : StatusCodes.CONFLICT,
                reply,
                Jackson.marshaller()
            )
        );
    }

    // Delete an inactive benchmark experiment
    private Route deleteBenchmark(String benchmarkId) {

        CompletionStage<BenchmarkReply> result =
            AskPattern.ask(
                coordinator,
                replyTo -> new DeleteBenchmark(
                    benchmarkId,
                    replyTo
                ),
                timeout,
                system.scheduler()
            );

        return onSuccess(result, reply -> {

            if (reply.success()) {

                return complete(
                    StatusCodes.OK,
                    reply,
                    Jackson.marshaller()
                );
            }

            var status =
                "Benchmark not found".equals(reply.error())
                    ? StatusCodes.NOT_FOUND
                    : StatusCodes.CONFLICT;

            return complete(
                status,
                reply,
                Jackson.marshaller()
            );
        });
    }
}