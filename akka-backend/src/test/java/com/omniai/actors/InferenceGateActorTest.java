package com.omniai.actors;

import akka.actor.testkit.typed.javadsl.ActorTestKit;
import akka.actor.testkit.typed.javadsl.TestProbe;
import akka.actor.typed.ActorRef;
import com.typesafe.config.ConfigFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.*;

class InferenceGateActorTest {

    private static final ActorTestKit testKit = ActorTestKit.create(
        com.omniai.support.TestSupport.config("""
            omniai.gate { permits = 2, max-queue = 2, max-queue-wait = 1500 ms, lease-timeout = 2 seconds }
            """));

    @AfterAll
    static void shutdown() { testKit.shutdownTestKit(); }

    private ActorRef<InferenceGateActor.Command> gate() {
        return testKit.spawn(InferenceGateActor.create());
    }

    private static InferenceGateActor.Acquire shared(String id, TestProbe<InferenceGateActor.Response> p) {
        return new InferenceGateActor.Acquire(id, "chat", false, p.ref());
    }

    private static InferenceGateActor.Acquire exclusive(String id, TestProbe<InferenceGateActor.Response> p) {
        return new InferenceGateActor.Acquire(id, "benchmark", true, p.ref());
    }

    private InferenceGateActor.Status status(ActorRef<InferenceGateActor.Command> gate) {
        TestProbe<InferenceGateActor.Status> probe = testKit.createTestProbe();
        gate.tell(new InferenceGateActor.GetStatus(probe.ref()));
        return probe.receiveMessage();
    }

    @Test
    void sharedLeasesRunUpToPermitsThenQueue() {
        var gate = gate();
        TestProbe<InferenceGateActor.Response> p = testKit.createTestProbe();

        gate.tell(shared("a", p));
        gate.tell(shared("b", p));
        gate.tell(shared("c", p));

        assertEquals("a", p.expectMessageClass(InferenceGateActor.Granted.class).leaseId());
        assertEquals("b", p.expectMessageClass(InferenceGateActor.Granted.class).leaseId());
        p.expectNoMessage(Duration.ofMillis(200));
        assertEquals(1, status(gate).queued());

        gate.tell(new InferenceGateActor.Release("a"));
        assertEquals("c", p.expectMessageClass(InferenceGateActor.Granted.class).leaseId());
    }

    @Test
    void exclusiveWaitsForAllAndBlocksLaterShared() {
        var gate = gate();
        TestProbe<InferenceGateActor.Response> p = testKit.createTestProbe();

        gate.tell(shared("chat-1", p));
        p.expectMessageClass(InferenceGateActor.Granted.class);

        gate.tell(exclusive("bench", p));
        gate.tell(shared("chat-2", p));   // FIFO: must not overtake the benchmark
        p.expectNoMessage(Duration.ofMillis(200));

        gate.tell(new InferenceGateActor.Release("chat-1"));
        assertEquals("bench", p.expectMessageClass(InferenceGateActor.Granted.class).leaseId());
        assertTrue(status(gate).exclusiveHeld());
        p.expectNoMessage(Duration.ofMillis(200));

        gate.tell(new InferenceGateActor.Release("bench"));
        assertEquals("chat-2", p.expectMessageClass(InferenceGateActor.Granted.class).leaseId());
    }

    @Test
    void rejectsWhenQueueIsFullAndIgnoresDuplicates() {
        var gate = gate();
        TestProbe<InferenceGateActor.Response> p = testKit.createTestProbe();

        gate.tell(exclusive("x", p));
        p.expectMessageClass(InferenceGateActor.Granted.class);
        gate.tell(shared("q1", p));
        gate.tell(shared("q1", p));       // duplicate, ignored
        gate.tell(shared("q2", p));
        gate.tell(shared("q3", p));       // queue (2) is full

        var rejected = p.expectMessageClass(InferenceGateActor.Rejected.class);
        assertEquals("q3", rejected.leaseId());
        assertEquals(2, status(gate).queued());
        assertEquals(1, status(gate).totalRejected());
    }

    @Test
    void releasingAWaitingLeaseCancelsIt() {
        var gate = gate();
        TestProbe<InferenceGateActor.Response> p = testKit.createTestProbe();
        gate.tell(exclusive("x", p));
        p.expectMessageClass(InferenceGateActor.Granted.class);
        gate.tell(shared("w", p));
        gate.tell(new InferenceGateActor.Release("w"));
        assertEquals(0, status(gate).queued());
    }

    @Test
    void expiresLongWaitsAndReclaimsStuckLeases() {
        var gate = gate();
        TestProbe<InferenceGateActor.Response> p = testKit.createTestProbe();

        gate.tell(exclusive("stuck", p));
        p.expectMessageClass(InferenceGateActor.Granted.class);
        gate.tell(shared("waiter", p));

        // Waited longer than max-queue-wait
        var expired = p.expectMessageClass(InferenceGateActor.Rejected.class, Duration.ofSeconds(4));
        assertEquals("waiter", expired.leaseId());

        // The never-released lease is reclaimed after lease-timeout
        TestProbe<InferenceGateActor.Response> later = testKit.createTestProbe();
        gate.tell(shared("later", later));
        later.expectMessageClass(InferenceGateActor.Granted.class, Duration.ofSeconds(4));

        var s = status(gate);
        assertEquals(1, s.totalExpired());
        assertEquals(1, s.totalReclaimed());
        assertEquals(1, s.active().size());
    }
}
