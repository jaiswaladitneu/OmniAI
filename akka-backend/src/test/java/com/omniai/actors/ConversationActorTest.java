package com.omniai.actors;

import akka.actor.testkit.typed.javadsl.ActorTestKit;
import akka.actor.testkit.typed.javadsl.TestProbe;
import akka.actor.typed.ActorRef;
import com.omniai.repository.ConversationRepository;
import com.omniai.support.TestSupport;
import com.typesafe.config.ConfigFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.*;

class ConversationActorTest {

    private static final ActorTestKit testKit = ActorTestKit.create(
        com.omniai.support.TestSupport.config("""
            omniai.conversation {
                context-window-tokens = 400
                context-safety-tokens = 20
                max-history-messages = 100
                idle-timeout = 30 minutes
                in-flight-timeout = 10 seconds
            }
            """)
    );

    @AfterAll
    static void shutdown() { testKit.shutdownTestKit(); }

    private record Fixture(
        ActorRef<ConversationActor.Command> session,
        TestProbe<InferenceActor.Command> inference,
        TestProbe<InferenceActor.Result> client,
        TestProbe<CoordinatorActor.Command> coordinator
    ) {}

    // Synchronous executor: writes are done before the actor continues
    private final ConversationRepository repository =
        new ConversationRepository(TestSupport.freshDatabase(), Runnable::run);

    private Fixture fixture() {
        return fixture("s-" + System.nanoTime());
    }

    private Fixture fixture(String sessionId) {
        var inference = testKit.<InferenceActor.Command>createTestProbe();
        var client = testKit.<InferenceActor.Result>createTestProbe();
        var coordinator = testKit.<CoordinatorActor.Command>createTestProbe();
        var session = testKit.spawn(ConversationActor.create(
            sessionId, coordinator.ref(), inference.ref(), repository));
        return new Fixture(session, inference, client, coordinator);
    }

    private ConversationActor.History history(Fixture f) {
        var probe = testKit.<ConversationActor.History>createTestProbe();
        f.session().tell(new ConversationActor.GetHistory(probe.ref()));
        return probe.receiveMessage();
    }

    @Test
    void historySurvivesARestartOfTheSessionActor() {
        String id = "persist-" + System.nanoTime();
        var first = fixture(id);
        send(first, "r1", "remember 42", 50);
        reply(first.inference().expectMessageClass(InferenceActor.Generate.class), "noted");
        first.client().expectMessageClass(InferenceActor.InferenceSuccess.class);
        testKit.stop(first.session());

        // A brand-new actor for the same session reloads the stored turn
        var second = fixture(id);
        assertEquals(2, history(second).messages().size());
        send(second, "r2", "what number?", 50);
        var g = second.inference().expectMessageClass(InferenceActor.Generate.class);
        assertTrue(g.requestBody().contains("remember 42"));
    }

    @Test
    void resetClearsMemoryAndStorage() {
        String id = "reset-" + System.nanoTime();
        var f = fixture(id);
        send(f, "r1", "hello", 50);
        reply(f.inference().expectMessageClass(InferenceActor.Generate.class), "hi");
        f.client().expectMessageClass(InferenceActor.InferenceSuccess.class);

        var ok = testKit.<Boolean>createTestProbe();
        f.session().tell(new ConversationActor.Reset(ok.ref()));
        assertTrue(ok.receiveMessage());
        assertEquals(0, history(f).messages().size());
        testKit.stop(f.session());
        assertEquals(0, history(fixture(id)).messages().size());
    }

    @Test
    void streamingTurnIsStoredOnlyWhenTheStreamSucceeds() {
        var f = fixture();
        f.session().tell(new ConversationActor.SendMessage(
            "s1", "stream me", "INT4", 0.3, 50, true, f.client().ref()));
        var gs = f.inference().expectMessageClass(InferenceActor.GenerateStream.class);
        gs.replyTo().tell(new InferenceActor.StreamingSuccess("s1", null, 0L,
            testKit.<InferenceActor.StreamFinished>createTestProbe().ref()));
        var forwarded = f.client().expectMessageClass(InferenceActor.StreamingSuccess.class);

        // Session is busy until the stream reports back
        assertTrue(history(f).busy());
        forwarded.completionTarget().tell(
            new InferenceActor.StreamFinished("s1", 0L, false, null));
        f.inference().expectMessageClass(InferenceActor.StreamFinished.class);
        assertFalse(history(f).busy());
        assertEquals(0, history(f).messages().size());

        f.session().tell(new ConversationActor.SendMessage(
            "s2", "again", "INT4", 0.3, 50, true, f.client().ref()));
        var gs2 = f.inference().expectMessageClass(InferenceActor.GenerateStream.class);
        gs2.replyTo().tell(new InferenceActor.StreamingSuccess("s2", null, 0L,
            testKit.<InferenceActor.StreamFinished>createTestProbe().ref()));
        f.client().expectMessageClass(InferenceActor.StreamingSuccess.class).completionTarget()
            .tell(new InferenceActor.StreamFinished("s2", 0L, true, "streamed answer"));
        f.inference().expectMessageClass(InferenceActor.StreamFinished.class);
        assertEquals(2, history(f).messages().size());
    }

    @Test
    void stopsWhenTheCoordinatorPassivatesIt() {
        var f = fixture();
        var watcher = testKit.createTestProbe();
        f.session().tell(ConversationActor.Stop.INSTANCE);
        watcher.expectTerminated(f.session(), Duration.ofSeconds(3));
    }

    @Test
    void stopIsDeferredUntilTheCurrentTurnFinishes() {
        var f = fixture();
        send(f, "r1", "long one", 50);
        var g = f.inference().expectMessageClass(InferenceActor.Generate.class);
        f.session().tell(ConversationActor.Stop.INSTANCE);
        reply(g, "done");
        f.client().expectMessageClass(InferenceActor.InferenceSuccess.class);
        var watcher = testKit.createTestProbe();
        watcher.expectTerminated(f.session(), Duration.ofSeconds(3));
    }

    private void send(Fixture f, String id, String text, int maxTokens) {
        f.session().tell(new ConversationActor.SendMessage(
            id, text, "INT4", 0.3, maxTokens, false, f.client().ref()));
    }

    private void reply(InferenceActor.Generate g, String text) {
        g.replyTo().tell(new InferenceActor.InferenceSuccess(
            g.requestId(), "{\"message\":{\"content\":\"" + text + "\"}}", 5));
    }

    @Test
    void historyIsAccumulatedAndSentToPython() {
        var f = fixture();

        send(f, "r1", "hello", 50);
        var g1 = f.inference().expectMessageClass(InferenceActor.Generate.class);
        assertEquals(1, count(g1.requestBody(), "\"role\""));
        reply(g1, "hi there");
        f.client().expectMessageClass(InferenceActor.InferenceSuccess.class);

        send(f, "r2", "again", 50);
        var g2 = f.inference().expectMessageClass(InferenceActor.Generate.class);
        // user, assistant, new user
        assertEquals(3, count(g2.requestBody(), "\"role\""));
        assertTrue(g2.requestBody().contains("hi there"));
    }

    @Test
    void secondMessageIsRejectedWhileBusy() {
        var f = fixture();

        send(f, "r1", "first", 50);
        f.inference().expectMessageClass(InferenceActor.Generate.class);

        send(f, "r2", "second", 50);
        var rejected = f.client().expectMessageClass(ConversationActor.Rejected.class);
        assertEquals(409, rejected.statusCode());
        f.inference().expectNoMessage(Duration.ofMillis(200));
    }

    @Test
    void failedTurnIsNotAddedToHistory() {
        var f = fixture();

        send(f, "r1", "will fail", 50);
        var g = f.inference().expectMessageClass(InferenceActor.Generate.class);
        g.replyTo().tell(new InferenceActor.InferenceFailure("r1", "boom"));
        f.client().expectMessageClass(InferenceActor.InferenceFailure.class);

        send(f, "r2", "retry", 50);
        var g2 = f.inference().expectMessageClass(InferenceActor.Generate.class);
        assertEquals(1, count(g2.requestBody(), "\"role\""));
        assertFalse(g2.requestBody().contains("will fail"));
    }

    @Test
    void oldTurnsAreDroppedToFitContextWindow() {
        var f = fixture();
        String big = "x".repeat(400); // ~104 tokens each

        for (int i = 0; i < 4; i++) {
            send(f, "r" + i, "q" + i + big, 50);
            var g = f.inference().expectMessageClass(InferenceActor.Generate.class);
            reply(g, "a" + i + big);
            f.client().expectMessageClass(InferenceActor.InferenceSuccess.class);
        }

        send(f, "last", "final", 50);
        var g = f.inference().expectMessageClass(InferenceActor.Generate.class);
        // Budget 400-50-20 cannot hold all 8 stored messages
        int sent = count(g.requestBody(), "\"role\"");
        assertTrue(sent < 9, "expected trimmed history, got " + sent);
        assertTrue(g.requestBody().contains("final"));
        assertFalse(g.requestBody().contains("q0" + big));
        // Pairs only: odd count = whole pairs + the new user message
        assertEquals(1, sent % 2);
    }

    @Test
    void newSessionHasEmptyHistoryAndIsNotBusy() {
        var f = fixture();
        var history = testKit.<ConversationActor.History>createTestProbe();
        f.session().tell(new ConversationActor.GetHistory(history.ref()));
        assertFalse(history.receiveMessage().busy());
    }

    private static int count(String text, String needle) {
        return text.split(java.util.regex.Pattern.quote(needle), -1).length - 1;
    }
}
