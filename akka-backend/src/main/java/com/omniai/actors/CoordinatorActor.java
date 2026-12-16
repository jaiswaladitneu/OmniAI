package com.omniai.actors;

import akka.actor.typed.ActorRef;
import akka.actor.typed.Behavior;
import akka.actor.typed.javadsl.Behaviors;

import com.omniai.services.PythonAIClient;

import java.time.Duration;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Queue;
import java.util.Set;

/**
 * Cluster-singleton entry point for chat. Owns the session registry:
 * it spawns one ConversationActor per chat session, routes each message
 * to the right session, and removes sessions that went idle.
 */
public class CoordinatorActor {

    public interface Command {}

    public record Ping(
        ActorRef<String> replyTo
    ) implements Command {}

    // New user message for a session (streaming or not)
    public record ChatMessage(
        String sessionId,
        String requestId,
        String userContent,
        String quantization,
        double temperature,
        int maxTokens,
        boolean streaming,
        ActorRef<InferenceActor.Result> replyTo
    ) implements Command {}

    // Clear a session's history
    public record ResetSession(
        String sessionId,
        ActorRef<Boolean> replyTo
    ) implements Command {}

    // Read a session's history
    public record GetSession(
        String sessionId,
        ActorRef<ConversationActor.History> replyTo
    ) implements Command {}

    // Sent by a ConversationActor when a turn ends (success, failure,
    // rejection or timeout); frees the admission slot
    public record TurnFinished(
        String sessionId,
        String requestId
    ) implements Command {}

    public record GetMetrics(
        ActorRef<MetricsActor.MetricsSnapshot> replyTo
    ) implements Command {}

    // Sent by an idle ConversationActor asking to be stopped
    public record PassivateSession(
        String sessionId,
        ActorRef<ConversationActor.Command> session
    ) implements Command {}

    private record QueuedChat(ChatMessage message, long enqueuedAtNanos) {}

    public static Behavior<Command> create() {

        return Behaviors.setup(context -> {

            context.getLog().info(
                "OmniAI Coordinator Actor initialized"
            );

            var config = context.getSystem().settings().config();

            PythonAIClient pythonClient = new PythonAIClient(
                config.getString("omniai.python.base-url"),
                config.getInt("omniai.python.timeout-seconds")
            );

            ActorRef<MetricsActor.Command> metricsActor =
                context.spawn(MetricsActor.create(), "metrics-actor");

            ActorRef<InferenceActor.Command> inferenceActor =
                context.spawn(
                    InferenceActor.create(pythonClient, metricsActor),
                    "inference-actor"
                );

            var admission = config.getConfig("omniai.admission");
            int maxConcurrent = admission.getInt("max-concurrent");
            int maxQueue = admission.getInt("max-queue");
            Duration maxQueueWait = admission.getDuration("max-queue-wait");

            // Admission control state: requests running in Python, requests
            // waiting for a slot, and sessions that already have either
            Set<String> running = new HashSet<>();
            Queue<QueuedChat> queue = new ArrayDeque<>();
            Set<String> busySessions = new HashSet<>();

            // Live sessions, owned exclusively by this actor
            Map<String, ActorRef<ConversationActor.Command>> sessions =
                new HashMap<>();

            // Unique suffix so a restarted session never clashes with the
            // name of an actor that is still stopping
            long[] incarnation = {0};

            java.util.function.Function<String, ActorRef<ConversationActor.Command>>
                sessionFor = sessionId -> sessions.computeIfAbsent(
                    sessionId,
                    id -> context.spawn(
                        ConversationActor.create(
                            id, context.getSelf(), inferenceActor
                        ),
                        "conversation-" + id + "-" + (++incarnation[0])
                    )
                );

            Runnable dispatchQueued = () -> {
                while (running.size() < maxConcurrent && !queue.isEmpty()) {
                    QueuedChat next = queue.poll();
                    ChatMessage m = next.message();
                    if (System.nanoTime() - next.enqueuedAtNanos()
                            > maxQueueWait.toNanos()) {
                        busySessions.remove(m.sessionId());
                        m.replyTo().tell(new ConversationActor.Rejected(
                            m.requestId(), 503,
                            "Server is busy; request waited too long in the queue"
                        ));
                        continue;
                    }
                    running.add(m.requestId());
                    sessionFor.apply(m.sessionId()).tell(
                        new ConversationActor.SendMessage(
                            m.requestId(), m.userContent(), m.quantization(),
                            m.temperature(), m.maxTokens(), m.streaming(),
                            m.replyTo()
                        )
                    );
                }
            };

            return Behaviors.receive(Command.class)

                .onMessage(Ping.class, message -> {
                    message.replyTo().tell("OmniAI Coordinator is active");
                    return Behaviors.same();
                })

                .onMessage(ChatMessage.class, message -> {

                    // One pending request per session
                    if (busySessions.contains(message.sessionId())) {
                        message.replyTo().tell(new ConversationActor.Rejected(
                            message.requestId(), 409,
                            "A response is still being generated for this session"
                        ));
                        return Behaviors.same();
                    }

                    // Queue is full: shed load instead of piling up
                    if (running.size() >= maxConcurrent
                            && queue.size() >= maxQueue) {
                        context.getLog().warn(
                            "Rejecting request {}: {} running, {} queued",
                            message.requestId(), running.size(), queue.size()
                        );
                        message.replyTo().tell(new ConversationActor.Rejected(
                            message.requestId(), 503,
                            "Server is busy; please retry shortly"
                        ));
                        return Behaviors.same();
                    }

                    busySessions.add(message.sessionId());
                    queue.add(new QueuedChat(message, System.nanoTime()));
                    context.getLog().info(
                        "Request {} admitted for session {} ({} running, {} queued)",
                        message.requestId(), message.sessionId(),
                        running.size(), queue.size()
                    );
                    dispatchQueued.run();
                    return Behaviors.same();
                })

                .onMessage(TurnFinished.class, message -> {
                    running.remove(message.requestId());
                    busySessions.remove(message.sessionId());
                    dispatchQueued.run();
                    return Behaviors.same();
                })

                .onMessage(ResetSession.class, message -> {
                    var session = sessions.get(message.sessionId());
                    if (session == null) {
                        // Nothing stored: already empty
                        message.replyTo().tell(true);
                    } else {
                        session.tell(new ConversationActor.Reset(message.replyTo()));
                    }
                    return Behaviors.same();
                })

                .onMessage(GetSession.class, message -> {
                    var session = sessions.get(message.sessionId());
                    if (session == null) {
                        message.replyTo().tell(new ConversationActor.History(
                            message.sessionId(), java.util.List.of(), false
                        ));
                    } else {
                        session.tell(new ConversationActor.GetHistory(message.replyTo()));
                    }
                    return Behaviors.same();
                })

                .onMessage(PassivateSession.class, message -> {
                    // Only remove if the registry still points at this actor
                    if (message.session().equals(sessions.get(message.sessionId()))) {
                        sessions.remove(message.sessionId());
                    }
                    message.session().tell(ConversationActor.Stop.INSTANCE);
                    return Behaviors.same();
                })

                .onMessage(GetMetrics.class, message -> {
                    metricsActor.tell(new MetricsActor.GetMetrics(message.replyTo()));
                    return Behaviors.same();
                })

                .build();
        });
    }
}
