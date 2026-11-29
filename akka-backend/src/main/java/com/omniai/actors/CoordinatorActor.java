package com.omniai.actors;

import akka.actor.typed.ActorRef;
import akka.actor.typed.Behavior;
import akka.actor.typed.javadsl.Behaviors;
import com.omniai.services.PythonAIClient;

public class CoordinatorActor {

    public interface Command {}

    public record Ping(
        ActorRef<String> replyTo
    ) implements Command {}

    public record GenerateResponse(
        String requestId,
        String requestBody,
        ActorRef<InferenceActor.Result> replyTo
    ) implements Command {}

    public record GetMetrics(
        ActorRef<MetricsActor.MetricsSnapshot> replyTo
    ) implements Command {}

    public static Behavior<Command> create() {

        return Behaviors.setup(context -> {

            context.getLog().info(
                "OmniAI Coordinator Actor initialized"
            );

            var config =
                context.getSystem().settings().config();

            PythonAIClient pythonClient =
                new PythonAIClient(
                    config.getString(
                        "omniai.python.base-url"
                    ),
                    config.getInt(
                        "omniai.python.timeout-seconds"
                    )
                );

            // Initialize Metrics Actor
            ActorRef<MetricsActor.Command> metricsActor =
                context.spawn(
                    MetricsActor.create(),
                    "metrics-actor"
                );

            // Initialize Inference Actor
            ActorRef<InferenceActor.Command> inferenceActor =
                context.spawn(
                    InferenceActor.create(
                        pythonClient,
                        metricsActor
                    ),
                    "inference-actor"
                );

            return Behaviors.receive(Command.class)

                .onMessage(Ping.class, message -> {

                    message.replyTo().tell(
                        "OmniAI Coordinator is active"
                    );

                    return Behaviors.same();
                })

                .onMessage(
                    GenerateResponse.class,
                    message -> {

                        context.getLog().info(
                            "Coordinator routing request: {}",
                            message.requestId()
                        );

                        inferenceActor.tell(
                            new InferenceActor.Generate(
                                message.requestId(),
                                message.requestBody(),
                                message.replyTo()
                            )
                        );

                        return Behaviors.same();
                    }
                )

                .onMessage(GetMetrics.class, message -> {

                    metricsActor.tell(
                        new MetricsActor.GetMetrics(
                            message.replyTo()
                        )
                    );

                    return Behaviors.same();
                })

                .build();
        });
    }
}