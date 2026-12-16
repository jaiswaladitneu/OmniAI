package com.omniai.actors;

import akka.actor.typed.ActorRef;
import akka.actor.typed.Behavior;
import akka.actor.typed.javadsl.Behaviors;

import com.omniai.services.PythonAIClient;

import java.util.HashMap;
import java.util.Map;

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

    public record GetMetrics(
        ActorRef<MetricsActor.MetricsSnapshot> replyTo
    ) implements Command {}

    // Sent by an idle ConversationActor asking to be stopped
    public record PassivateSession(
        String sessionId,
        ActorRef<ConversationActor.Command> session
    ) implements Command {}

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

            return Behaviors.receive(Command.class)

                .onMessage(Ping.class, message -> {
                    message.replyTo().tell("OmniAI Coordinator is active");
                    return Behaviors.same();
                })

                .onMessage(ChatMessage.class, message -> {
                    context.getLog().info(
                        "Coordinator routing request {} to session {}",
                        message.requestId(), message.sessionId()
                    );
                    sessionFor.apply(message.sessionId()).tell(
                        new ConversationActor.SendMessage(
                            message.requestId(),
                            message.userContent(),
                            message.quantization(),
                            message.temperature(),
                            message.maxTokens(),
                            message.streaming(),
                            message.replyTo()
                        )
                    );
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
