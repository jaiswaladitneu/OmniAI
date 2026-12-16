package com.omniai.actors;

import akka.actor.testkit.typed.javadsl.ActorTestKit;
import akka.actor.testkit.typed.javadsl.TestProbe;
import com.sun.net.httpserver.HttpServer;
import com.typesafe.config.ConfigFactory;
import org.junit.jupiter.api.Test;

import java.net.InetSocketAddress;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;

import static org.junit.jupiter.api.Assertions.*;

class CoordinatorAdmissionTest {

    @Test
    void limitsConcurrencyQueuesAndRejectsOverflow() throws Exception {
        CountDownLatch release = new CountDownLatch(1);
        HttpServer python = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        python.createContext("/", exchange -> {
            try { release.await(); } catch (InterruptedException ignored) {}
            byte[] body = "{\"message\":{\"content\":\"ok\"}}".getBytes();
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        python.setExecutor(java.util.concurrent.Executors.newCachedThreadPool());
        python.start();

        ActorTestKit testKit = ActorTestKit.create(com.omniai.support.TestSupport.config("""
            omniai.python.base-url = "http://127.0.0.1:%d"
            omniai.python.timeout-seconds = 30
            omniai.gate { permits = 1, max-queue = 1, max-queue-wait = 30 seconds, lease-timeout = 60 seconds }
            """.formatted(python.getAddress().getPort())));

        try {
            var gate = testKit.spawn(InferenceGateActor.create());
            var repository = new com.omniai.repository.ConversationRepository(
                com.omniai.support.TestSupport.freshDatabase(), Runnable::run);
            var coordinator = testKit.spawn(CoordinatorActor.create(gate, repository));
            TestProbe<InferenceActor.Result> a = testKit.createTestProbe();
            TestProbe<InferenceActor.Result> b = testKit.createTestProbe();
            TestProbe<InferenceActor.Result> c = testKit.createTestProbe();
            TestProbe<InferenceActor.Result> a2 = testKit.createTestProbe();

            coordinator.tell(chat("sa", "ra", a));   // runs
            coordinator.tell(chat("sb", "rb", b));   // queued
            coordinator.tell(chat("sc", "rc", c));   // queue full
            coordinator.tell(chat("sa", "ra2", a2)); // same session busy

            var overflow = c.expectMessageClass(ConversationActor.Rejected.class);
            assertEquals(503, overflow.statusCode());
            var busy = a2.expectMessageClass(ConversationActor.Rejected.class);
            assertEquals(409, busy.statusCode());

            // Nothing finishes while Python is held open
            a.expectNoMessage(Duration.ofMillis(300));
            b.expectNoMessage(Duration.ofMillis(100));

            release.countDown();
            a.expectMessageClass(InferenceActor.InferenceSuccess.class, Duration.ofSeconds(10));
            b.expectMessageClass(InferenceActor.InferenceSuccess.class, Duration.ofSeconds(10));

            // Slots are free again
            TestProbe<InferenceActor.Result> d = testKit.createTestProbe();
            coordinator.tell(chat("sd", "rd", d));
            d.expectMessageClass(InferenceActor.InferenceSuccess.class, Duration.ofSeconds(10));
        } finally {
            release.countDown();
            testKit.shutdownTestKit();
            python.stop(0);
        }
    }

    private CoordinatorActor.ChatMessage chat(
        String session, String request, TestProbe<InferenceActor.Result> probe
    ) {
        return new CoordinatorActor.ChatMessage(
            session, request, "hi", "INT4", 0.3, 50, false, probe.ref());
    }
}
