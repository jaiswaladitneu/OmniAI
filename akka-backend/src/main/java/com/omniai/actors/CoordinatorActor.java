package com.omniai.actors;

import akka.actor.typed.ActorRef;
import akka.actor.typed.Behavior;
import akka.actor.typed.SupervisorStrategy;
import akka.actor.typed.javadsl.Behaviors;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import com.omniai.repository.ConversationRepository;
import com.omniai.services.PythonAIClient;

import java.time.Duration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Cluster-singleton entry point for chat and data insights.
 *
 *  - Session registry: one ConversationActor per chat session, created on
 *    demand and removed when idle.
 *  - Admission: every chat turn and insight request must obtain a lease
 *    from the InferenceGateActor before anything is sent to Python.
 *  - One pending request per session (409 otherwise).
 *  - Supervision: children are restarted with backoff if they crash.
 */
public class CoordinatorActor {

    public interface Command {}

    public record Ping(ActorRef<String> replyTo) implements Command {}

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

    public record ResetSession(
        String sessionId,
        ActorRef<Boolean> replyTo
    ) implements Command {}

    public record GetSession(
        String sessionId,
        ActorRef<ConversationActor.History> replyTo
    ) implements Command {}

    public record GetMetrics(
        ActorRef<MetricsActor.MetricsSnapshot> replyTo
    ) implements Command {}

    public record PassivateSession(
        String sessionId,
        ActorRef<ConversationActor.Command> session
    ) implements Command {}

    public record TurnFinished(
        String sessionId,
        String requestId
    ) implements Command {}

    /** Ask the LLM a question about a dataset, using its statistics. */
    public record InsightRequest(
        String requestId,
        String datasetName,
        JsonNode statistics,
        String question,
        ActorRef<InsightReply> replyTo
    ) implements Command {}

    public record InsightReply(
        boolean success,
        int statusCode,
        String answer,
        String error,
        long latencyMs
    ) {}

    public record GetStatus(ActorRef<Status> replyTo) implements Command {}

    public record Status(
        int liveSessions,
        int busySessions,
        int waitingForGate,
        List<String> sessionIds
    ) {}

    // Internal
    private record GateReply(InferenceGateActor.Response response) implements Command {}

    private record InsightResult(InferenceActor.Result result) implements Command {}

    private static final int INSIGHT_MAX_TOKENS = 600;

    public static Behavior<Command> create(
        ActorRef<InferenceGateActor.Command> gate,
        ConversationRepository conversations
    ) {

        return Behaviors.setup(context -> {

            context.getLog().info("OmniAI Coordinator Actor initialized");

            var config = context.getSystem().settings().config();
            ObjectMapper objectMapper = new ObjectMapper();

            PythonAIClient pythonClient = new PythonAIClient(
                config.getString("omniai.python.base-url"),
                config.getInt("omniai.python.timeout-seconds")
            );

            // Metrics keep their counters if a message ever fails
            ActorRef<MetricsActor.Command> metricsActor = context.spawn(
                Behaviors.supervise(MetricsActor.create())
                    .onFailure(SupervisorStrategy.resume()),
                "metrics-actor"
            );

            // Stateless: restart with backoff on failure
            ActorRef<InferenceActor.Command> inferenceActor = context.spawn(
                Behaviors.supervise(InferenceActor.create(pythonClient, metricsActor))
                    .onFailure(SupervisorStrategy.restartWithBackoff(
                        Duration.ofMillis(200), Duration.ofSeconds(5), 0.2
                    )),
                "inference-actor"
            );

            ActorRef<InferenceGateActor.Response> gateAdapter =
                context.messageAdapter(InferenceGateActor.Response.class, GateReply::new);

            ActorRef<InferenceActor.Result> insightAdapter =
                context.messageAdapter(InferenceActor.Result.class, InsightResult::new);

            Map<String, ActorRef<ConversationActor.Command>> sessions = new HashMap<>();
            Set<String> busySessions = new HashSet<>();
            Map<String, ChatMessage> awaitingLease = new HashMap<>();
            Map<String, InsightRequest> insightsAwaitingLease = new HashMap<>();
            Map<String, InsightRequest> insightsRunning = new HashMap<>();
            Map<String, Long> insightStart = new HashMap<>();
            long[] incarnation = {0};

            java.util.function.Function<String, ActorRef<ConversationActor.Command>>
                sessionFor = sessionId -> sessions.computeIfAbsent(
                    sessionId,
                    id -> context.spawn(
                        // History is reloaded from SQLite after a restart
                        Behaviors.supervise(ConversationActor.create(
                                id, context.getSelf(), inferenceActor, conversations))
                            .onFailure(SupervisorStrategy.restartWithBackoff(
                                Duration.ofMillis(200), Duration.ofSeconds(5), 0.2
                            )),
                        "conversation-" + id + "-" + (++incarnation[0])
                    )
                );

            return Behaviors.receive(Command.class)

                .onMessage(Ping.class, message -> {
                    message.replyTo().tell("OmniAI Coordinator is active");
                    return Behaviors.same();
                })

                .onMessage(ChatMessage.class, message -> {
                    if (busySessions.contains(message.sessionId())) {
                        message.replyTo().tell(new ConversationActor.Rejected(
                            message.requestId(), 409,
                            "A response is still being generated for this session"
                        ));
                        return Behaviors.same();
                    }
                    busySessions.add(message.sessionId());
                    awaitingLease.put(message.requestId(), message);
                    gate.tell(new InferenceGateActor.Acquire(
                        message.requestId(), "chat", false, gateAdapter
                    ));
                    return Behaviors.same();
                })

                .onMessage(InsightRequest.class, message -> {
                    insightsAwaitingLease.put(message.requestId(), message);
                    gate.tell(new InferenceGateActor.Acquire(
                        message.requestId(), "insight", false, gateAdapter
                    ));
                    return Behaviors.same();
                })

                .onMessage(GateReply.class, wrapped -> {
                    var response = wrapped.response();
                    String id = response.leaseId();

                    ChatMessage chat = awaitingLease.remove(id);
                    if (chat != null) {
                        if (response instanceof InferenceGateActor.Granted) {
                            sessionFor.apply(chat.sessionId()).tell(
                                new ConversationActor.SendMessage(
                                    chat.requestId(), chat.userContent(),
                                    chat.quantization(), chat.temperature(),
                                    chat.maxTokens(), chat.streaming(), chat.replyTo()
                                )
                            );
                        } else if (response instanceof InferenceGateActor.Rejected r) {
                            busySessions.remove(chat.sessionId());
                            chat.replyTo().tell(new ConversationActor.Rejected(
                                chat.requestId(), 503, "Server is busy: " + r.reason()
                            ));
                        }
                        return Behaviors.same();
                    }

                    InsightRequest insight = insightsAwaitingLease.remove(id);
                    if (insight != null) {
                        if (response instanceof InferenceGateActor.Granted) {
                            String body = buildInsightRequest(objectMapper, insight);
                            insightsRunning.put(id, insight);
                            insightStart.put(id, System.nanoTime());
                            inferenceActor.tell(new InferenceActor.Generate(
                                id, body, insightAdapter
                            ));
                        } else if (response instanceof InferenceGateActor.Rejected r) {
                            insight.replyTo().tell(new InsightReply(
                                false, 503, null, "Server is busy: " + r.reason(), 0
                            ));
                        }
                        return Behaviors.same();
                    }

                    // Lease nobody is waiting for any more: give it back
                    if (response instanceof InferenceGateActor.Granted) {
                        gate.tell(new InferenceGateActor.Release(id));
                    }
                    return Behaviors.same();
                })

                .onMessage(InsightResult.class, wrapped -> {
                    var result = wrapped.result();
                    String id = result instanceof InferenceActor.InferenceSuccess s
                        ? s.requestId()
                        : result instanceof InferenceActor.InferenceFailure f
                            ? f.requestId() : null;
                    InsightRequest insight = id == null ? null : insightsRunning.remove(id);
                    if (insight == null) {
                        return Behaviors.same();
                    }
                    gate.tell(new InferenceGateActor.Release(id));
                    long latencyMs = (System.nanoTime() - insightStart.remove(id)) / 1_000_000;

                    if (result instanceof InferenceActor.InferenceSuccess success) {
                        String answer = null;
                        try {
                            JsonNode content = objectMapper.readTree(success.responseBody())
                                .path("message").path("content");
                            answer = content.isTextual() ? content.asText() : null;
                        } catch (Exception ignored) {
                            // handled below
                        }
                        insight.replyTo().tell(answer == null
                            ? new InsightReply(false, 502, null, "Unreadable model response", latencyMs)
                            : new InsightReply(true, 200, answer, null, latencyMs));
                    } else {
                        insight.replyTo().tell(new InsightReply(
                            false, 502, null, "Inference failed", latencyMs
                        ));
                    }
                    return Behaviors.same();
                })

                .onMessage(TurnFinished.class, message -> {
                    gate.tell(new InferenceGateActor.Release(message.requestId()));
                    busySessions.remove(message.sessionId());
                    return Behaviors.same();
                })

                .onMessage(ResetSession.class, message -> {
                    var session = sessions.get(message.sessionId());
                    if (session != null) {
                        session.tell(new ConversationActor.Reset(message.replyTo()));
                    } else if (busySessions.contains(message.sessionId())) {
                        message.replyTo().tell(false);
                    } else {
                        // Not in memory: clear what is stored
                        conversations.deleteSession(message.sessionId())
                            .whenComplete((ok, error) -> message.replyTo().tell(error == null));
                    }
                    return Behaviors.same();
                })

                .onMessage(GetSession.class, message -> {
                    // Spawning loads the stored history, if any
                    sessionFor.apply(message.sessionId()).tell(
                        new ConversationActor.GetHistory(message.replyTo())
                    );
                    return Behaviors.same();
                })

                .onMessage(PassivateSession.class, message -> {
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

                .onMessage(GetStatus.class, message -> {
                    message.replyTo().tell(new Status(
                        sessions.size(),
                        busySessions.size(),
                        awaitingLease.size() + insightsAwaitingLease.size(),
                        List.copyOf(sessions.keySet())
                    ));
                    return Behaviors.same();
                })

                .build();
        });
    }

    /**
     * Akka decides what the model sees: a compact, bounded summary of the
     * dataset statistics plus the user's question.
     */
    static String buildInsightRequest(ObjectMapper mapper, InsightRequest request) {
        String stats = request.statistics() == null ? "{}" : request.statistics().toString();
        if (stats.length() > 6000) {
            stats = stats.substring(0, 6000) + " …(truncated)";
        }

        ObjectNode body = mapper.createObjectNode();
        var messages = body.putArray("messages");
        messages.addObject()
            .put("role", "system")
            .put("content",
                "You are a data analyst. Answer only from the dataset statistics "
                + "provided. Quote concrete numbers, say clearly when the statistics "
                + "are not enough to answer, and keep the answer under 200 words.");
        messages.addObject()
            .put("role", "user")
            .put("content",
                "Dataset: " + request.datasetName() + "\n"
                + "Statistics (JSON): " + stats + "\n\n"
                + "Question: " + request.question());
        body.put("quantization", "INT4");
        body.put("temperature", 0.2);
        body.put("max_tokens", INSIGHT_MAX_TOKENS);
        return body.toString();
    }
}
