package com.omniai.actors;

import akka.actor.testkit.typed.javadsl.ActorTestKit;
import akka.actor.testkit.typed.javadsl.TestProbe;
import akka.actor.typed.ActorRef;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.omniai.models.BenchmarkModels.*;
import com.omniai.repository.BenchmarkRepository;
import com.omniai.services.PythonBenchmarkClient;
import com.omniai.support.TestSupport;
import com.sun.net.httpserver.HttpServer;
import com.typesafe.config.ConfigFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class BenchmarkCoordinatorActorTest {

    private static final ObjectMapper mapper = new ObjectMapper();
    private static final AtomicInteger calls = new AtomicInteger();
    private static final AtomicInteger failNext = new AtomicInteger();
    private static final AtomicReference<CountDownLatch> hold = new AtomicReference<>();
    private static HttpServer python;
    private static ActorTestKit testKit;

    @BeforeAll
    static void start() {
        python = TestSupport.server();
        python.createContext("/api/v1/benchmarks/model-sizes", ex ->
            TestSupport.respond(ex, 200, "application/json",
                "{\"unit\":\"MB\",\"modelSizes\":{\"qwen2.5:1.5b\":986.0}}"));
        python.createContext("/api/v1/benchmarks/run", ex -> {
            var request = mapper.readTree(TestSupport.body(ex));
            calls.incrementAndGet();
            CountDownLatch latch = hold.get();
            if (latch != null) {
                try { latch.await(10, TimeUnit.SECONDS); } catch (InterruptedException ignored) {}
            }
            boolean fail = failNext.getAndUpdate(n -> Math.max(0, n - 1)) > 0;
            String metrics = fail ? "null" : """
                {"latencyMs":120.0,"ttftMs":30.0,"tpotMs":10.0,"tokensPerSecond":45.0,
                 "promptTokens":12,"completionTokens":40,"modelLoadMs":1.0,
                 "generationMs":90.0,"promptEvaluationMs":8.0,"memoryUsageMb":null}""";
            String run = """
                {"id":"%s","model":"qwen2.5:1.5b","quantization":"%s","prompt":%s,
                 "response":"ok","repetition":%d,"isWarmup":%s,"metrics":%s,
                 "status":"%s","error":%s,"timestamp":"%s"}"""
                .formatted(java.util.UUID.randomUUID(), request.path("quantization").asText(),
                    mapper.writeValueAsString(request.path("prompt").asText()),
                    request.path("repetition").asInt(), request.path("isWarmup").asBoolean(),
                    metrics, fail ? "failed" : "completed",
                    fail ? "\"model error\"" : "null", Instant.now());
            TestSupport.respond(ex, 200, "application/json", run);
        });
        python.start();

        testKit = ActorTestKit.create(com.omniai.support.TestSupport.config("""
            omniai.gate { permits = 2, max-queue = 20, max-queue-wait = 30 seconds, lease-timeout = 60 seconds }
            omniai.benchmark { max-retries = 1, retry-backoff = 100 ms }
            """));
    }

    @AfterAll
    static void stop() {
        testKit.shutdownTestKit();
        python.stop(0);
    }

    private record Fixture(
        ActorRef<BenchmarkCoordinatorActor.Command> coordinator,
        ActorRef<InferenceGateActor.Command> gate,
        BenchmarkRepository repository
    ) {}

    private Fixture fixture(BenchmarkRepository repository) {
        var gate = testKit.spawn(InferenceGateActor.create());
        var client = new PythonBenchmarkClient(TestSupport.baseUrl(python), 30);
        var coordinator = testKit.spawn(
            BenchmarkCoordinatorActor.create(client, repository, gate));
        return new Fixture(coordinator, gate, repository);
    }

    private Fixture fixture() {
        return fixture(new BenchmarkRepository(TestSupport.freshDatabase()));
    }

    private static BenchmarkConfig config(int reps) {
        return new BenchmarkConfig("test", List.of(Quantization.INT4, Quantization.INT8),
            List.of("What is a mutex?"), reps, 1, 0.2, 32);
    }

    private BenchmarkCoordinatorActor.BenchmarkReply start(Fixture f, BenchmarkConfig config) {
        TestProbe<BenchmarkCoordinatorActor.BenchmarkReply> probe = testKit.createTestProbe();
        f.coordinator().tell(new BenchmarkCoordinatorActor.StartBenchmark(config, probe.ref()));
        return probe.receiveMessage();
    }

    private BenchmarkExperiment get(Fixture f, String id) {
        TestProbe<BenchmarkCoordinatorActor.BenchmarkReply> probe = testKit.createTestProbe();
        f.coordinator().tell(new BenchmarkCoordinatorActor.GetBenchmark(id, probe.ref()));
        return probe.receiveMessage().experiment();
    }

    private BenchmarkExperiment awaitStatus(Fixture f, String id, String status) {
        long deadline = System.currentTimeMillis() + 15_000;
        BenchmarkExperiment experiment;
        do {
            experiment = get(f, id);
            if (status.equals(experiment.status())) return experiment;
            try { Thread.sleep(50); } catch (InterruptedException ignored) {}
        } while (System.currentTimeMillis() < deadline);
        fail("Expected " + status + " but was " + experiment.status());
        return null;
    }

    @Test
    void runsTheWholePlanAndPersistsSummaries() throws Exception {
        var f = fixture();
        var reply = start(f, config(2));
        assertTrue(reply.success());
        String id = reply.experiment().id();

        var done = awaitStatus(f, id, "completed");
        assertEquals(config(2).totalRuns(), done.runs().size());   // 2 x (1 warm-up + 2 reps)
        assertEquals(2, done.summaries().size());
        assertEquals(986.0, done.summaries().get(0).modelSizeMb(), 0.001);

        var stored = f.repository().findById(id).orElseThrow();
        assertEquals("completed", stored.status());
        assertEquals(6, stored.runs().size());
    }

    @Test
    void rejectsInvalidConfigurationsAndASecondBenchmark() {
        var f = fixture();
        assertFalse(start(f, new BenchmarkConfig("", List.of(Quantization.INT4),
            List.of("p"), 1, 0, 0.2, 32)).success());
        assertFalse(start(f, new BenchmarkConfig("x", List.of(Quantization.INT4, Quantization.INT4),
            List.of("p"), 1, 0, 0.2, 32)).success());
        assertFalse(start(f, new BenchmarkConfig("x", List.of(Quantization.INT4),
            List.of(" "), 1, 0, 0.2, 32)).success());
        assertFalse(start(f, new BenchmarkConfig("x", List.of(Quantization.INT4),
            List.of("p"), 11, 0, 0.2, 32)).success());
        assertFalse(start(f, new BenchmarkConfig("x", List.of(Quantization.INT4),
            List.of("p"), 1, 9, 0.2, 32)).success());
        assertFalse(start(f, new BenchmarkConfig("x", List.of(Quantization.INT4),
            List.of("p"), 1, 0, 2.0, 32)).success());
        assertFalse(start(f, new BenchmarkConfig("x", List.of(Quantization.INT4),
            List.of("p"), 1, 0, 0.2, 0)).success());

        hold.set(new CountDownLatch(1));
        try {
            var first = start(f, config(1));
            assertTrue(first.success());
            var second = start(f, config(1));
            assertFalse(second.success());
            assertEquals("Another benchmark is already running", second.error());
        } finally {
            hold.get().countDown();
            hold.set(null);
        }
    }

    @Test
    void retriesATransientFailureOnce() {
        var f = fixture();
        int before = calls.get();
        failNext.set(1);
        String id = start(f, new BenchmarkConfig("retry", List.of(Quantization.INT4),
            List.of("p"), 1, 0, 0.2, 32)).experiment().id();

        var done = awaitStatus(f, id, "completed");
        assertEquals(1, done.runs().size());
        assertEquals("completed", done.runs().get(0).status());
        assertEquals(2, calls.get() - before);        // failed attempt + retry
    }

    @Test
    void recordsAFailureWhenRetriesAreExhausted() {
        var f = fixture();
        failNext.set(5);
        String id = start(f, new BenchmarkConfig("fail", List.of(Quantization.INT4),
            List.of("p"), 1, 0, 0.2, 32)).experiment().id();
        var done = awaitStatus(f, id, "completed");
        failNext.set(0);
        assertEquals("failed", done.runs().get(0).status());
        assertEquals(1, done.summaries().get(0).failedRuns());
    }

    @Test
    void cancelStopsBeforeTheNextRunAndHoldsAnExclusiveLease() {
        var f = fixture();
        hold.set(new CountDownLatch(1));
        String id;
        try {
            id = start(f, config(3)).experiment().id();

            // While a run is in progress the benchmark holds an exclusive lease
            TestProbe<InferenceGateActor.Status> statusProbe = testKit.createTestProbe();
            statusProbe.awaitAssert(Duration.ofSeconds(5), () -> {
                f.gate().tell(new InferenceGateActor.GetStatus(statusProbe.ref()));
                assertTrue(statusProbe.receiveMessage().exclusiveHeld());
                return null;
            });

            TestProbe<BenchmarkCoordinatorActor.BenchmarkReply> probe = testKit.createTestProbe();
            f.coordinator().tell(new BenchmarkCoordinatorActor.CancelBenchmark(id, probe.ref()));
            assertTrue(probe.receiveMessage().success());

            f.coordinator().tell(new BenchmarkCoordinatorActor.DeleteBenchmark(id, probe.ref()));
            assertFalse(probe.receiveMessage().success());     // still running
        } finally {
            hold.get().countDown();
            hold.set(null);
        }

        var cancelled = awaitStatus(f, id, "cancelled");
        assertTrue(cancelled.runs().size() < config(3).totalRuns());

        // Lease is handed back once the benchmark stops
        TestProbe<InferenceGateActor.Status> statusProbe = testKit.createTestProbe();
        f.gate().tell(new InferenceGateActor.GetStatus(statusProbe.ref()));
        assertEquals(0, statusProbe.receiveMessage().inUse());

        TestProbe<BenchmarkCoordinatorActor.BenchmarkReply> probe = testKit.createTestProbe();
        f.coordinator().tell(new BenchmarkCoordinatorActor.CancelBenchmark(id, probe.ref()));
        assertFalse(probe.receiveMessage().success());          // not running any more
        f.coordinator().tell(new BenchmarkCoordinatorActor.DeleteBenchmark(id, probe.ref()));
        assertTrue(probe.receiveMessage().success());
        f.coordinator().tell(new BenchmarkCoordinatorActor.DeleteBenchmark(id, probe.ref()));
        assertFalse(probe.receiveMessage().success());          // already gone
    }

    @Test
    void marksInterruptedBenchmarksFailedOnRecovery() throws Exception {
        var repository = new BenchmarkRepository(TestSupport.freshDatabase());
        var config = config(1);
        repository.saveExperiment(new BenchmarkExperiment("crashed", config, "running",
            List.of(), List.of(),
            new BenchmarkProgress("crashed", "running", config.totalRuns(), 0, null, null, null, 0.0, 10L),
            Instant.now().toString(), null, null, null));

        var f = fixture(repository);
        TestProbe<List<BenchmarkExperiment>> list = testKit.createTestProbe();
        f.coordinator().tell(new BenchmarkCoordinatorActor.ListBenchmarks(list.ref()));
        var recovered = list.receiveMessage().get(0);

        assertEquals("failed", recovered.status());
        assertEquals("Benchmark interrupted by backend restart", recovered.error());
        assertEquals("failed", repository.findById("crashed").orElseThrow().status());
        assertNull(get(f, "missing"));
    }
}
