package com.omniai.actors;

import akka.actor.typed.ActorRef;
import akka.actor.typed.Behavior;
import akka.actor.typed.javadsl.AbstractBehavior;
import akka.actor.typed.javadsl.ActorContext;
import akka.actor.typed.javadsl.Behaviors;
import akka.actor.typed.javadsl.Receive;
import akka.actor.typed.javadsl.StashBuffer;
import akka.actor.typed.javadsl.TimerScheduler;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import com.omniai.repository.ConversationRepository;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/**
 * One actor per chat session. The actor owns the conversation history,
 * so the frontend sends only the newest user message.
 *
 * Coordination done here (not in Python):
 *  - Conversation state: history lives in the actor, not in the client.
 *  - Context-window management: decides which past turns fit into the
 *    model's context budget and builds the exact prompt sent to Python.
 *  - Single-flight per session: rejects a second message while a reply
 *    is still being generated, keeping the history consistent.
 *  - Atomic turns: a user message enters history only together with a
 *    successful assistant reply; failed or cancelled turns are discarded.
 *  - Lifecycle: passivates itself after a period of inactivity, and
 *    clears a stuck in-flight turn after a safety timeout.
 *  - Durability: history is stored in SQLite and loaded asynchronously
 *    when the actor starts; messages arriving meanwhile are stashed. A
 *    passivated, crashed or restarted session therefore keeps its history.
 */
public class ConversationActor
    extends AbstractBehavior<ConversationActor.Command> {

    public interface Command {}

    /** Reply sent back to the HTTP route when a request is refused. */
    public record Rejected(
        String requestId,
        int statusCode,
        String error
    ) implements InferenceActor.Result {}

    public record SendMessage(
        String requestId,
        String userContent,
        String quantization,
        double temperature,
        int maxTokens,
        boolean streaming,
        ActorRef<InferenceActor.Result> replyTo
    ) implements Command {}

    public record Reset(
        ActorRef<Boolean> replyTo
    ) implements Command {}

    public record GetHistory(
        ActorRef<History> replyTo
    ) implements Command {}

    public record History(
        String sessionId,
        List<Turn> messages,
        boolean busy
    ) {}

    public record Turn(String role, String content) {}

    // Internal: result of the inference actor
    private record WrappedResult(
        InferenceActor.Result result
    ) implements Command {}

    // Internal: the HTTP route finished relaying a stream
    private record WrappedStreamFinished(
        InferenceActor.StreamFinished finished
    ) implements Command {}

    private record InFlightTimeout(String requestId) implements Command {}

    private enum Idle implements Command { INSTANCE }

    // Internal: stored history finished loading
    private record HistoryLoaded(
        ConversationRepository.LoadedHistory history,
        Throwable error
    ) implements Command {}

    private static final Logger log = LoggerFactory.getLogger(ConversationActor.class);
    private static final int STASH_CAPACITY = 100;

    /** Sent by the coordinator once it has stopped routing to this actor. */
    public enum Stop implements Command { INSTANCE }

    // Model context window configured in Ollama (num_ctx)
    private final int contextWindowTokens;
    // Tokens reserved for formatting overhead per request
    private final int contextSafetyTokens;
    private final int maxHistoryMessages;
    private final Duration inFlightTimeout;

    private final String sessionId;
    private final ActorRef<CoordinatorActor.Command> coordinator;
    private final ActorRef<InferenceActor.Command> inferenceActor;
    private final ActorRef<InferenceActor.Result> resultAdapter;
    private final ActorRef<InferenceActor.StreamFinished> streamFinishedAdapter;
    private final TimerScheduler<Command> timers;
    private final ObjectMapper objectMapper = new ObjectMapper();

    private final Deque<Turn> history = new ArrayDeque<>();
    private final ConversationRepository repository;

    // Sequence number of the next stored message
    private long nextSeq;

    // Current in-flight turn (null when idle)
    private SendMessage inFlight;

    // Set when the coordinator stopped routing here during a turn
    private boolean stopAfterTurn;

    public static Behavior<Command> create(
        String sessionId,
        ActorRef<CoordinatorActor.Command> coordinator,
        ActorRef<InferenceActor.Command> inferenceActor,
        ConversationRepository repository
    ) {
        return Behaviors.setup(context ->
            Behaviors.withTimers(timers ->
                Behaviors.withStash(STASH_CAPACITY, stash -> {
                    int limit = context.getSystem().settings().config()
                        .getInt("omniai.conversation.max-history-messages");
                    context.pipeToSelf(
                        repository.loadSession(sessionId, limit),
                        HistoryLoaded::new
                    );
                    return loading(context, timers, stash, sessionId,
                        coordinator, inferenceActor, repository);
                })
            )
        );
    }

    // Wait for stored history before handling anything else
    private static Behavior<Command> loading(
        ActorContext<Command> context,
        TimerScheduler<Command> timers,
        StashBuffer<Command> stash,
        String sessionId,
        ActorRef<CoordinatorActor.Command> coordinator,
        ActorRef<InferenceActor.Command> inferenceActor,
        ConversationRepository repository
    ) {
        return Behaviors.receive(Command.class)
            .onMessage(HistoryLoaded.class, loaded -> {
                var actor = new ConversationActor(
                    context, timers, sessionId, coordinator, inferenceActor, repository
                );
                if (loaded.error() != null) {
                    // Keep serving the session; it just starts empty
                    context.getLog().warn(
                        "Cannot load history for session {}", sessionId, loaded.error()
                    );
                } else {
                    actor.history.addAll(loaded.history().turns());
                    actor.nextSeq = loaded.history().nextSeq();
                }
                return stash.unstashAll(actor);
            })
            .onAnyMessage(message -> {
                if (stash.isFull()) {
                    context.getLog().warn("Stash full for session {}", sessionId);
                    if (message instanceof SendMessage send) {
                        send.replyTo().tell(new Rejected(
                            send.requestId(), 503, "Session is still loading"
                        ));
                        coordinator.tell(new CoordinatorActor.TurnFinished(
                            sessionId, send.requestId()
                        ));
                    }
                } else {
                    stash.stash(message);
                }
                return Behaviors.same();
            })
            .build();
    }

    private ConversationActor(
        ActorContext<Command> context,
        TimerScheduler<Command> timers,
        String sessionId,
        ActorRef<CoordinatorActor.Command> coordinator,
        ActorRef<InferenceActor.Command> inferenceActor,
        ConversationRepository repository
    ) {
        super(context);
        this.repository = repository;
        this.timers = timers;
        this.sessionId = sessionId;
        this.coordinator = coordinator;
        this.inferenceActor = inferenceActor;

        var config = context.getSystem().settings().config()
            .getConfig("omniai.conversation");
        this.contextWindowTokens = config.getInt("context-window-tokens");
        this.contextSafetyTokens = config.getInt("context-safety-tokens");
        this.maxHistoryMessages = config.getInt("max-history-messages");
        this.inFlightTimeout = config.getDuration("in-flight-timeout");

        this.resultAdapter = context.messageAdapter(
            InferenceActor.Result.class, WrappedResult::new
        );
        this.streamFinishedAdapter = context.messageAdapter(
            InferenceActor.StreamFinished.class, WrappedStreamFinished::new
        );

        // Passivate after inactivity; reset by every incoming message
        context.setReceiveTimeout(
            config.getDuration("idle-timeout"), Idle.INSTANCE
        );

        context.getLog().info(
            "Conversation actor started for session {}", sessionId
        );
    }

    @Override
    public Receive<Command> createReceive() {
        return newReceiveBuilder()
            .onMessage(SendMessage.class, this::onSendMessage)
            .onMessage(WrappedResult.class, this::onResult)
            .onMessage(WrappedStreamFinished.class, this::onStreamFinished)
            .onMessage(InFlightTimeout.class, this::onInFlightTimeout)
            .onMessage(Reset.class, this::onReset)
            .onMessage(GetHistory.class, this::onGetHistory)
            .onMessageEquals(Idle.INSTANCE, this::onIdle)
            .onMessageEquals(Stop.INSTANCE, this::onStop)
            .build();
    }

    private Behavior<Command> onSendMessage(SendMessage message) {

        if (inFlight != null) {
            message.replyTo().tell(new Rejected(
                message.requestId(),
                409,
                "A response is still being generated for this session"
            ));
            releaseSlot(message.requestId());
            return this;
        }

        String requestBody;
        try {
            requestBody = buildRequestBody(message);
        } catch (Exception error) {
            getContext().getLog().error("Cannot build inference request", error);
            message.replyTo().tell(new Rejected(
                message.requestId(), 500, "Cannot build inference request"
            ));
            releaseSlot(message.requestId());
            return this;
        }

        inFlight = message;
        timers.startSingleTimer(
            message.requestId(),
            new InFlightTimeout(message.requestId()),
            inFlightTimeout
        );

        if (message.streaming()) {
            inferenceActor.tell(new InferenceActor.GenerateStream(
                message.requestId(), requestBody, resultAdapter
            ));
        } else {
            inferenceActor.tell(new InferenceActor.Generate(
                message.requestId(), requestBody, resultAdapter
            ));
        }

        return this;
    }

    private Behavior<Command> onResult(WrappedResult wrapped) {

        InferenceActor.Result result = wrapped.result();
        String requestId = requestIdOf(result);

        if (inFlight == null || !inFlight.requestId().equals(requestId)) {
            // Late reply for a turn that already timed out
            if (result instanceof InferenceActor.StreamingSuccess late) {
                late.completionTarget().tell(new InferenceActor.StreamFinished(
                    late.requestId(), late.startTime(), false, null
                ));
            }
            return this;
        }

        SendMessage turn = inFlight;

        if (result instanceof InferenceActor.InferenceSuccess success) {
            String reply = extractAssistantContent(success.responseBody());
            if (reply != null) {
                commitTurn(turn.userContent(), reply);
            }
            finishInFlight();
            turn.replyTo().tell(success);

        } else if (result instanceof InferenceActor.StreamingSuccess streaming) {
            // Keep the turn open until the route reports the stream outcome.
            // Route the completion through this actor so it can record the reply.
            turn.replyTo().tell(new InferenceActor.StreamingSuccess(
                streaming.requestId(),
                streaming.publisher(),
                streaming.startTime(),
                streamFinishedAdapter
            ));

        } else {
            finishInFlight();
            turn.replyTo().tell(result);
        }

        return this;
    }

    private Behavior<Command> onStreamFinished(WrappedStreamFinished wrapped) {

        InferenceActor.StreamFinished finished = wrapped.finished();

        // Metrics are always recorded by the inference actor
        inferenceActor.tell(finished);

        if (inFlight == null || !inFlight.requestId().equals(finished.requestId())) {
            return this;
        }

        if (finished.successful() && finished.assistantContent() != null) {
            commitTurn(inFlight.userContent(), finished.assistantContent());
        } else {
            getContext().getLog().info(
                "Discarding unsuccessful turn {} in session {}",
                finished.requestId(), sessionId
            );
        }

        finishInFlight();
        return this;
    }

    private Behavior<Command> onInFlightTimeout(InFlightTimeout timeout) {
        if (inFlight != null && inFlight.requestId().equals(timeout.requestId())) {
            getContext().getLog().warn(
                "Turn {} in session {} timed out; releasing session",
                timeout.requestId(), sessionId
            );
            finishInFlight();
        }
        return this;
    }

    private Behavior<Command> onReset(Reset message) {
        if (inFlight != null) {
            message.replyTo().tell(false);
            return this;
        }
        history.clear();
        // Same single-threaded executor as appends: order is preserved
        repository.deleteSession(sessionId).whenComplete((ok, error) -> {
            if (error != null) log.error("Cannot delete session {}", sessionId, error);
        });
        message.replyTo().tell(true);
        return this;
    }

    private Behavior<Command> onGetHistory(GetHistory message) {
        message.replyTo().tell(new History(
            sessionId, List.copyOf(history), inFlight != null
        ));
        return this;
    }

    private Behavior<Command> onIdle() {
        if (inFlight != null) {
            return this;
        }
        // Ask the coordinator to stop routing here; it replies with Stop.
        // Stopping directly could drop a message already on its way.
        coordinator.tell(new CoordinatorActor.PassivateSession(
            sessionId, getContext().getSelf()
        ));
        return this;
    }

    private Behavior<Command> onStop() {
        if (inFlight != null) {
            stopAfterTurn = true;
            return this;
        }
        getContext().getLog().info(
            "Session {} idle; conversation actor stopped", sessionId
        );
        return Behaviors.stopped();
    }

    // Tell the coordinator this request no longer occupies an admission slot
    private void releaseSlot(String requestId) {
        coordinator.tell(new CoordinatorActor.TurnFinished(sessionId, requestId));
    }

    private void commitTurn(String userContent, String assistantContent) {
        history.addLast(new Turn("user", userContent));
        history.addLast(new Turn("assistant", assistantContent));
        long seq = nextSeq;
        nextSeq += 2;
        repository.appendTurn(sessionId, seq, userContent, assistantContent)
            .whenComplete((ok, error) -> {
                if (error != null) log.error("Cannot store turn for {}", sessionId, error);
            });
        while (history.size() > maxHistoryMessages) {
            history.removeFirst();
        }
    }

    private void finishInFlight() {
        if (inFlight != null) {
            timers.cancel(inFlight.requestId());
            releaseSlot(inFlight.requestId());
        }
        inFlight = null;
        if (stopAfterTurn) {
            getContext().getSelf().tell(Stop.INSTANCE);
        }
    }

    /**
     * Builds the Python request: the newest user message plus as many of
     * the most recent turns as fit into the context budget. Turns are
     * dropped in user/assistant pairs so the model never sees a reply
     * without the question that caused it.
     */
    private String buildRequestBody(SendMessage message) {

        int budget = contextWindowTokens
            - message.maxTokens()
            - contextSafetyTokens
            - estimateTokens(message.userContent());

        List<Turn> turns = new ArrayList<>(history);
        List<Turn> selected = new ArrayList<>();

        // Walk backwards in pairs (assistant, then the user before it)
        for (int i = turns.size() - 1; i >= 1; i -= 2) {
            Turn assistant = turns.get(i);
            Turn user = turns.get(i - 1);
            int cost = estimateTokens(user.content())
                + estimateTokens(assistant.content());
            if (cost > budget) {
                break;
            }
            budget -= cost;
            selected.add(0, assistant);
            selected.add(0, user);
        }

        if (selected.size() < turns.size()) {
            getContext().getLog().info(
                "Session {}: sending {} of {} history messages (context budget)",
                sessionId, selected.size(), turns.size()
            );
        }

        ObjectNode body = objectMapper.createObjectNode();
        ArrayNode messages = body.putArray("messages");
        for (Turn turn : selected) {
            messages.addObject()
                .put("role", turn.role())
                .put("content", turn.content());
        }
        messages.addObject()
            .put("role", "user")
            .put("content", message.userContent());

        body.put("quantization", message.quantization());
        body.put("temperature", message.temperature());
        body.put("max_tokens", message.maxTokens());

        return body.toString();
    }

    // Rough token estimate (~4 characters per token for English text)
    private static int estimateTokens(String text) {
        return text.length() / 4 + 4;
    }

    private String extractAssistantContent(String responseBody) {
        try {
            JsonNode content = objectMapper.readTree(responseBody)
                .path("message").path("content");
            return content.isTextual() ? content.asText() : null;
        } catch (Exception error) {
            getContext().getLog().warn("Cannot parse inference response", error);
            return null;
        }
    }

    private static String requestIdOf(InferenceActor.Result result) {
        if (result instanceof InferenceActor.InferenceSuccess r) return r.requestId();
        if (result instanceof InferenceActor.InferenceFailure r) return r.requestId();
        if (result instanceof InferenceActor.StreamingSuccess r) return r.requestId();
        if (result instanceof Rejected r) return r.requestId();
        return null;
    }
}
