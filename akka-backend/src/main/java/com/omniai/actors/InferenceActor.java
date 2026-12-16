package com.omniai.actors;

// Import Akka Typed actor components
import akka.actor.typed.ActorRef;
import akka.actor.typed.Behavior;
import akka.actor.typed.javadsl.Behaviors;

// Import the Python backend client
import com.omniai.services.PythonAIClient;

// Import components required for HTTP streaming
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.util.List;
import java.util.concurrent.Flow;


public class InferenceActor {

    // Base interface for incoming actor messages
    public interface Command {}

    // Base interface for inference results
    public interface Result {}

    // Command for non-streaming inference
    public record Generate(
        String requestId,
        String requestBody,
        ActorRef<Result> replyTo
    ) implements Command {}

    // Command for streaming inference
    public record GenerateStream(
        String requestId,
        String requestBody,
        ActorRef<Result> replyTo
    ) implements Command {}

    // Successful non-streaming inference result
    public record InferenceSuccess(
        String requestId,
        String responseBody,
        long latencyMs
    ) implements Result {}

    // Failed inference result
    public record InferenceFailure(
        String requestId,
        String error
    ) implements Result {}

    // Streaming response containing the data publisher
    public record StreamingSuccess(
        String requestId,
        Flow.Publisher<List<ByteBuffer>> publisher,
        long startTime,
        // Receives the outcome once the HTTP route finishes relaying
        ActorRef<StreamFinished> completionTarget
    ) implements Result {}

    // Internal message for completed non-streaming inference
    private record InferenceCompleted(
        String requestId,
        String responseBody,
        Throwable error,
        long startTime,
        ActorRef<Result> replyTo
    ) implements Command {}

    // Internal message indicating streaming headers arrived
    private record StreamInitialized(
        String requestId,
        HttpResponse<
            Flow.Publisher<List<ByteBuffer>>
        > response,
        Throwable error,
        long startTime,
        ActorRef<Result> replyTo
    ) implements Command {}

    // Message sent when streaming finishes or fails
    public record StreamFinished(
        String requestId,
        long startTime,
        boolean successful,
        // Full assistant reply from the final "done" event, if any
        String assistantContent
    ) implements Command {}

    // Create the Inference Actor
    public static Behavior<Command> create(
        PythonAIClient pythonClient,
        ActorRef<MetricsActor.Command> metricsActor
    ) {

        // Initialize the actor context
        return Behaviors.setup(context -> {

            // Log actor initialization
            context.getLog().info(
                "OmniAI Inference Actor initialized"
            );

            // Define how incoming messages are processed
            return Behaviors.receive(Command.class)

                // Handle non-streaming requests
                .onMessage(Generate.class, message -> {

                    // Log the incoming request
                    context.getLog().info(
                        "Inference request received: {}",
                        message.requestId()
                    );

                    // Record inference start time
                    long startTime = System.nanoTime();

                    // Notify the Metrics Actor
                    metricsActor.tell(
                        new MetricsActor.RequestStarted(
                            message.requestId()
                        )
                    );

                    // Execute Python inference asynchronously
                    context.pipeToSelf(
                        pythonClient.chat(
                            message.requestBody()
                        ),

                        // Convert the asynchronous result
                        // into an actor message
                        (response, error) ->
                            new InferenceCompleted(
                                message.requestId(),
                                response,
                                error,
                                startTime,
                                message.replyTo()
                            )
                    );

                    // Keep the current actor behavior
                    return Behaviors.same();
                })

                // Handle completed non-streaming inference
                .onMessage(
                    InferenceCompleted.class,
                    message -> {

                        // Calculate total latency
                        long latencyMs =
                            (System.nanoTime()
                                - message.startTime())
                                / 1_000_000;

                        // Check whether inference failed
                        if (message.error() != null) {

                            // Log the failure
                            context.getLog().error(
                                "Inference failed: {}",
                                message.requestId(),
                                message.error()
                            );

                            // Update failure metrics
                            metricsActor.tell(
                                new MetricsActor.RequestFailed(
                                    message.requestId(),
                                    latencyMs
                                )
                            );

                            // Return failure to the caller
                            message.replyTo().tell(
                                new InferenceFailure(
                                    message.requestId(),
                                    message.error().toString()
                                )
                            );

                        } else {

                            // Log successful inference
                            context.getLog().info(
                                "Inference completed: {} in {} ms",
                                message.requestId(),
                                latencyMs
                            );

                            // Update success metrics
                            metricsActor.tell(
                                new MetricsActor.RequestSucceeded(
                                    message.requestId(),
                                    latencyMs
                                )
                            );

                            // Return the complete response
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

                // Handle streaming inference requests
                .onMessage(
                    GenerateStream.class,
                    message -> {

                        // Log the streaming request
                        context.getLog().info(
                            "Streaming request received: {}",
                            message.requestId()
                        );

                        // Record streaming start time
                        long startTime = System.nanoTime();

                        // Register the request as active
                        metricsActor.tell(
                            new MetricsActor.RequestStarted(
                                message.requestId()
                            )
                        );

                        // Initiate streaming asynchronously
                        context.pipeToSelf(
                            pythonClient.streamChat(
                                message.requestBody()
                            ),

                            // Send the HTTP response or error
                            // back to this actor
                            (response, error) ->
                                new StreamInitialized(
                                    message.requestId(),
                                    response,
                                    error,
                                    startTime,
                                    message.replyTo()
                                )
                        );

                        return Behaviors.same();
                    }
                )

                // Handle the initial streaming HTTP response
                .onMessage(
                    StreamInitialized.class,
                    message -> {

                        // Calculate elapsed initialization time
                        long latencyMs =
                            (System.nanoTime()
                                - message.startTime())
                                / 1_000_000;

                        // Check for connection or request errors
                        if (message.error() != null) {

                            // Log the streaming failure
                            context.getLog().error(
                                "Stream initialization failed: {}",
                                message.requestId(),
                                message.error()
                            );

                            // Record the failed request
                            metricsActor.tell(
                                new MetricsActor.RequestFailed(
                                    message.requestId(),
                                    latencyMs
                                )
                            );

                            // Notify the caller
                            message.replyTo().tell(
                                new InferenceFailure(
                                    message.requestId(),
                                    message.error().toString()
                                )
                            );

                            return Behaviors.same();
                        }

                        // Retrieve the HTTP response status
                        int statusCode =
                            message.response().statusCode();

                        // Check for an unsuccessful HTTP response
                        if (statusCode < 200
                                || statusCode >= 300) {

                            // Cancel the unused response publisher
                            cancelPublisher(
                                message.response().body()
                            );

                            // Record the failed request
                            metricsActor.tell(
                                new MetricsActor.RequestFailed(
                                    message.requestId(),
                                    latencyMs
                                )
                            );

                            // Notify the caller about the HTTP error
                            message.replyTo().tell(
                                new InferenceFailure(
                                    message.requestId(),
                                    "Python returned HTTP "
                                        + statusCode
                                )
                            );

                            return Behaviors.same();
                        }

                        // Log successful stream initialization
                        context.getLog().info(
                            "Stream initialized: {}",
                            message.requestId()
                        );

                        // Forward the publisher to the caller
                        message.replyTo().tell(
                            new StreamingSuccess(
                                message.requestId(),
                                message.response().body(),
                                message.startTime(),
                                context.getSelf()
                                    .<StreamFinished>narrow()
                            )
                        );

                        // Do not record success yet:
                        // the stream is still generating data
                        return Behaviors.same();
                    }
                )

                // Handle actual streaming completion
                .onMessage(
                    StreamFinished.class,
                    message -> {

                        // Calculate total streaming latency
                        long latencyMs =
                            (System.nanoTime()
                                - message.startTime())
                                / 1_000_000;

                        // Check whether streaming succeeded
                        if (message.successful()) {

                            // Record successful streaming
                            metricsActor.tell(
                                new MetricsActor.RequestSucceeded(
                                    message.requestId(),
                                    latencyMs
                                )
                            );

                            // Log successful completion
                            context.getLog().info(
                                "Stream completed: {} in {} ms",
                                message.requestId(),
                                latencyMs
                            );

                        } else {

                            // Record failed or cancelled streaming
                            metricsActor.tell(
                                new MetricsActor.RequestFailed(
                                    message.requestId(),
                                    latencyMs
                                )
                            );

                            // Log unsuccessful completion
                            context.getLog().warn(
                                "Stream failed or cancelled: {}",
                                message.requestId()
                            );
                        }

                        return Behaviors.same();
                    }
                )

                // Build the actor behavior
                .build();
        });
    }

    // Cancel a publisher whose response body is not needed
    private static void cancelPublisher(
        Flow.Publisher<List<ByteBuffer>> publisher
    ) {

        // Subscribe only to cancel the unused stream
        publisher.subscribe(
            new Flow.Subscriber<List<ByteBuffer>>() {

                // Called when the subscription is established
                @Override
                public void onSubscribe(
                    Flow.Subscription subscription
                ) {

                    // Cancel further data transmission
                    subscription.cancel();
                }

                // No data processing is required
                @Override
                public void onNext(
                    List<ByteBuffer> item
                ) {}

                // No additional error processing is required
                @Override
                public void onError(Throwable error) {}

                // No additional completion processing is required
                @Override
                public void onComplete() {}
            }
        );
    }
}