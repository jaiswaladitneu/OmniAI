package com.omniai.actors;

import akka.actor.typed.ActorRef;
import akka.actor.typed.Behavior;
import akka.actor.typed.javadsl.Behaviors;

import com.omniai.models.BenchmarkModels.BenchmarkRun;
import com.omniai.models.BenchmarkModels.BenchmarkRunRequest;
import com.omniai.services.PythonBenchmarkClient;

public class BenchmarkWorkerActor {

    // Messages accepted by the worker actor
    public interface Command {
    }

    // Results returned to the coordinator
    public interface Result {
    }

    // Request to execute an individual benchmark run
    public record ExecuteRun(
        String benchmarkId,
        BenchmarkRunRequest request,
        ActorRef<Result> replyTo
    ) implements Command {
    }

    // Successful benchmark execution
    public record RunSucceeded(
        String benchmarkId,
        BenchmarkRun run
    ) implements Result {
    }

    // Failed benchmark execution
    public record RunFailed(
        String benchmarkId,
        BenchmarkRunRequest request,
        String error
    ) implements Result {
    }

    // Internal message for asynchronous completion
    private record RunCompleted(
        String benchmarkId,
        BenchmarkRunRequest request,
        BenchmarkRun run,
        Throwable error,
        ActorRef<Result> replyTo
    ) implements Command {
    }

    public static Behavior<Command> create(
        PythonBenchmarkClient pythonClient
    ) {

        return Behaviors.setup(context -> {

            context.getLog().info(
                "Benchmark Worker Actor initialized"
            );

            return Behaviors.receive(Command.class)

                // Receive benchmark execution request
                .onMessage(ExecuteRun.class, message -> {

                    context.getLog().info(
                        "Executing benchmark {} | Model: {} | "
                        + "Repetition: {} | Warmup: {}",
                        message.benchmarkId(),
                        message.request().quantization(),
                        message.request().repetition(),
                        message.request().isWarmup()
                    );

                    // Execute Python request asynchronously
                    context.pipeToSelf(
                        pythonClient.executeRun(
                            message.request()
                        ),
                        (result, error) -> new RunCompleted(
                            message.benchmarkId(),
                            message.request(),
                            result,
                            error,
                            message.replyTo()
                        )
                    );

                    return Behaviors.same();
                })

                // Process completed asynchronous request
                .onMessage(RunCompleted.class, message -> {

                    // Handle network or API errors
                    if (message.error() != null) {

                        context.getLog().error(
                            "Benchmark request failed: {}",
                            message.benchmarkId(),
                            message.error()
                        );

                        message.replyTo().tell(
                            new RunFailed(
                                message.benchmarkId(),
                                message.request(),
                                message.error().toString()
                            )
                        );

                        return Behaviors.same();
                    }

                    BenchmarkRun run = message.run();

                    // HTTP 200 does not guarantee inference success
                    if (
                        run == null ||
                        !"completed".equals(run.status()) ||
                        run.metrics() == null
                    ) {

                        String error =
                            run != null && run.error() != null
                                ? run.error()
                                : "Benchmark inference failed";

                        message.replyTo().tell(
                            new RunFailed(
                                message.benchmarkId(),
                                message.request(),
                                error
                            )
                        );

                        return Behaviors.same();
                    }

                    context.getLog().info(
                        "Benchmark completed | Model: {} | "
                        + "Latency: {} ms | Throughput: {} tokens/s",
                        run.quantization(),
                        run.metrics().latencyMs(),
                        run.metrics().tokensPerSecond()
                    );

                    // Return successful result to coordinator
                    message.replyTo().tell(
                        new RunSucceeded(
                            message.benchmarkId(),
                            run
                        )
                    );

                    return Behaviors.same();
                })

                .build();
        });
    }
}