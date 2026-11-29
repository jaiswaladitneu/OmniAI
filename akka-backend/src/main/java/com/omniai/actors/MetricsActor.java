package com.omniai.actors;

import akka.actor.typed.ActorRef;
import akka.actor.typed.Behavior;
import akka.actor.typed.javadsl.Behaviors;

import java.util.HashSet;
import java.util.Set;

public class MetricsActor {

    public interface Command {}

    public record RequestStarted(
        String requestId
    ) implements Command {}

    public record RequestSucceeded(
        String requestId,
        long latencyMs
    ) implements Command {}

    public record RequestFailed(
        String requestId,
        long latencyMs
    ) implements Command {}

    public record GetMetrics(
        ActorRef<MetricsSnapshot> replyTo
    ) implements Command {}

    public record MetricsSnapshot(
        long totalRequests,
        long successfulRequests,
        long failedRequests,
        long activeRequests,
        double averageLatencyMs,
        long minLatencyMs,
        long maxLatencyMs,
        double successRate
    ) {}

    private long totalRequests = 0;
    private long successfulRequests = 0;
    private long failedRequests = 0;

    private long totalLatencyMs = 0;
    private long minLatencyMs = Long.MAX_VALUE;
    private long maxLatencyMs = 0;

    private final Set<String> activeRequests =
        new HashSet<>();

    public static Behavior<Command> create() {

        return Behaviors.setup(context -> {

            context.getLog().info(
                "OmniAI Metrics Actor initialized"
            );

            return new MetricsActor().behavior();
        });
    }

    private Behavior<Command> behavior() {

        return Behaviors.receive(Command.class)

            .onMessage(RequestStarted.class, message -> {

                if (activeRequests.add(
                        message.requestId()
                )) {
                    totalRequests++;
                }

                return Behaviors.same();
            })

            .onMessage(RequestSucceeded.class, message -> {

                if (activeRequests.remove(
                        message.requestId()
                )) {
                    successfulRequests++;

                    recordLatency(message.latencyMs());
                }

                return Behaviors.same();
            })

            .onMessage(RequestFailed.class, message -> {

                if (activeRequests.remove(
                        message.requestId()
                )) {
                    failedRequests++;

                    recordLatency(message.latencyMs());
                }

                return Behaviors.same();
            })

            .onMessage(GetMetrics.class, message -> {

                long completedRequests =
                    successfulRequests + failedRequests;

                double averageLatency =
                    completedRequests == 0
                    ? 0.0
                    : (double) totalLatencyMs
                        / completedRequests;

                double successRate =
                    completedRequests == 0
                    ? 0.0
                    : (successfulRequests * 100.0)
                        / completedRequests;

                MetricsSnapshot snapshot =
                    new MetricsSnapshot(
                        totalRequests,
                        successfulRequests,
                        failedRequests,
                        activeRequests.size(),
                        averageLatency,
                        completedRequests == 0
                            ? 0
                            : minLatencyMs,
                        maxLatencyMs,
                        successRate
                    );

                message.replyTo().tell(snapshot);

                return Behaviors.same();
            })

            .build();
    }

    private void recordLatency(long latencyMs) {

        totalLatencyMs += latencyMs;

        minLatencyMs = Math.min(
            minLatencyMs,
            latencyMs
        );

        maxLatencyMs = Math.max(
            maxLatencyMs,
            latencyMs
        );
    }
}