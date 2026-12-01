package com.omniai.actors;

// Import ActorRef to communicate with other actors
import akka.actor.typed.ActorRef;

// Import Behavior to define actor behavior
import akka.actor.typed.Behavior;

// Import Behaviors to create and configure actors
import akka.actor.typed.javadsl.Behaviors;

// Import the client for communicating with Python
import com.omniai.services.PythonAIClient;


public class CoordinatorActor {

    // Base interface for all Coordinator Actor commands
    public interface Command {}

    // Command to check whether the Coordinator is active
    public record Ping(
        ActorRef<String> replyTo
    ) implements Command {}

    // Command for non-streaming inference
    public record GenerateResponse(

        // Unique request identifier
        String requestId,

        // JSON request body
        String requestBody,

        // Actor reference for returning the result
        ActorRef<InferenceActor.Result> replyTo

    ) implements Command {}

    // NEW: Command for streaming inference
    public record GenerateStreamingResponse(

        // Unique streaming request identifier
        String requestId,

        // JSON request body
        String requestBody,

        // Actor reference for returning the streaming result
        ActorRef<InferenceActor.Result> replyTo

    ) implements Command {}

    // Command to retrieve inference metrics
    public record GetMetrics(
        ActorRef<MetricsActor.MetricsSnapshot> replyTo
    ) implements Command {}

    // Create the Coordinator Actor
    public static Behavior<Command> create() {

        // Initialize the actor context
        return Behaviors.setup(context -> {

            // Log actor initialization
            context.getLog().info(
                "OmniAI Coordinator Actor initialized"
            );

            // Retrieve application configuration
            var config =
                context.getSystem().settings().config();

            // Initialize the Python HTTP client
            PythonAIClient pythonClient =
                new PythonAIClient(

                    // Retrieve Python backend URL
                    config.getString(
                        "omniai.python.base-url"
                    ),

                    // Retrieve configured request timeout
                    config.getInt(
                        "omniai.python.timeout-seconds"
                    )
                );

            // Create the Metrics Actor as a child actor
            ActorRef<MetricsActor.Command> metricsActor =
                context.spawn(
                    MetricsActor.create(),
                    "metrics-actor"
                );

            // Create the Inference Actor as a child actor
            ActorRef<InferenceActor.Command> inferenceActor =
                context.spawn(

                    // Pass required dependencies
                    InferenceActor.create(
                        pythonClient,
                        metricsActor
                    ),

                    // Assign a name to the actor
                    "inference-actor"
                );

            // Define incoming message handlers
            return Behaviors.receive(Command.class)

                // Handle health-check messages
                .onMessage(Ping.class, message -> {

                    // Send confirmation to the caller
                    message.replyTo().tell(
                        "OmniAI Coordinator is active"
                    );

                    // Preserve existing actor behavior
                    return Behaviors.same();
                })

                // Handle non-streaming inference requests
                .onMessage(
                    GenerateResponse.class,
                    message -> {

                        // Log the incoming request
                        context.getLog().info(
                            "Coordinator routing request: {}",
                            message.requestId()
                        );

                        // Forward the request to Inference Actor
                        inferenceActor.tell(
                            new InferenceActor.Generate(
                                message.requestId(),
                                message.requestBody(),
                                message.replyTo()
                            )
                        );

                        // Continue processing other messages
                        return Behaviors.same();
                    }
                )

                // NEW: Handle streaming inference requests
                .onMessage(
                    GenerateStreamingResponse.class,
                    message -> {

                        // Log the incoming streaming request
                        context.getLog().info(
                            "Coordinator routing streaming request: {}",
                            message.requestId()
                        );

                        // Forward the streaming request
                        // to the Inference Actor
                        inferenceActor.tell(
                            new InferenceActor.GenerateStream(

                                // Forward the request ID
                                message.requestId(),

                                // Forward the JSON payload
                                message.requestBody(),

                                // Forward the original reply address
                                message.replyTo()
                            )
                        );

                        // Continue processing other messages
                        return Behaviors.same();
                    }
                )

                // Handle metrics retrieval requests
                .onMessage(GetMetrics.class, message -> {

                    // Forward the request to the Metrics Actor
                    metricsActor.tell(
                        new MetricsActor.GetMetrics(
                            message.replyTo()
                        )
                    );

                    // Preserve existing actor behavior
                    return Behaviors.same();
                })

                // Build the complete actor behavior
                .build();
        });
    }
}