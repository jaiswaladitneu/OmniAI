package com.omniai.actors;

import akka.actor.typed.ActorRef;
import akka.actor.typed.Behavior;
import akka.actor.typed.javadsl.Behaviors;
import com.omniai.services.PythonAIClient;

public class InferenceActor {

    public interface Command {}

    public interface Result {}

    public record Generate(
        String requestId,
        String requestBody,
        ActorRef<Result> replyTo
    ) implements Command {}

    public record InferenceSuccess(
        String requestId,
        String responseBody,
        long latencyMs
    ) implements Result {}

    public record InferenceFailure(
        String requestId,
        String error
    ) implements Result {}

    private record InferenceCompleted(
        String requestId,
        String responseBody,
        Throwable error,
        long startTime,
        ActorRef<Result> replyTo
    ) implements Command {}

    public static Behavior<Command> create(
        PythonAIClient pythonClient,
        ActorRef<MetricsActor.Command> metricsActor
    ) {

        return Behaviors.setup(context -> {

            context.getLog().info(
                "OmniAI Inference Actor initialized"
            );

            return Behaviors.receive(Command.class)

                .onMessage(Generate.class, message -> {

                    context.getLog().info(
                        "Inference request received: {}",
                        message.requestId()
                    );

                    long startTime = System.nanoTime();

                    // Notify Metrics Actor
                    metricsActor.tell(
                        new MetricsActor.RequestStarted(
                            message.requestId()
                        )
                    );

                    context.pipeToSelf(
                        pythonClient.chat(
                            message.requestBody()
                        ),
                        (response, error) ->
                            new InferenceCompleted(
                                message.requestId(),
                                response,
                                error,
                                startTime,
                                message.replyTo()
                            )
                    );

                    return Behaviors.same();
                })

                .onMessage(
                    InferenceCompleted.class,
                    message -> {

                        long latencyMs =
                            (System.nanoTime()
                                - message.startTime())
                                / 1_000_000;

                        if (message.error() != null) {

                            context.getLog().error(
                                "Inference failed: {}",
                                message.requestId(),
                                message.error()
                            );

                            // Record failure
                            metricsActor.tell(
                                new MetricsActor.RequestFailed(
                                    message.requestId(),
                                    latencyMs
                                )
                            );

                            message.replyTo().tell(
                                new InferenceFailure(
                                    message.requestId(),
                                    message.error().toString()
                                )
                            );

                        } else {

                            context.getLog().info(
                                "Inference completed: {} in {} ms",
                                message.requestId(),
                                latencyMs
                            );

                            // Record success
                            metricsActor.tell(
                                new MetricsActor.RequestSucceeded(
                                    message.requestId(),
                                    latencyMs
                                )
                            );

                            message.replyTo().tell(
                                new InferenceSuccess(
                                    message.requestId(),
                                    message.responseBody(),
                                    latencyMs
                                )
                            );
                        }

                        return Behaviors.same();
                    }
                )

                .build();
        });
    }
}