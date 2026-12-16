package com.omniai.api;

import akka.actor.testkit.typed.javadsl.ActorTestKit;
import akka.http.javadsl.Http;
import akka.http.javadsl.ServerBinding;
import akka.http.javadsl.server.Directives;

import com.fasterxml.jackson.databind.ObjectMapper;

import com.omniai.actors.BenchmarkCoordinatorActor;
import com.omniai.actors.CoordinatorActor;
import com.omniai.actors.InferenceGateActor;
import com.omniai.repository.BenchmarkRepository;
import com.omniai.repository.ConversationRepository;
import com.omniai.services.PythonBenchmarkClient;
import com.omniai.support.TestSupport;
import com.sun.net.httpserver.HttpServer;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/** Error paths: Python failing, a busy session, and a full inference gate. */
class FailureIntegrationTest {

    private static final ObjectMapper mapper = new ObjectMapper();
    private static final HttpClient http = HttpClient.newHttpClient();
    private static final CountDownLatch release = new CountDownLatch(1);

    private static HttpServer python;
    private static ActorTestKit testKit;
    private static ServerBinding binding;
    private static String base;

    @BeforeAll
    static void start() throws Exception {
        python = TestSupport.server();
        python.createContext("/", ex -> {
            String body = TestSupport.body(ex);
            if (body.contains("hold")) {
                try { release.await(10, TimeUnit.SECONDS); } catch (InterruptedException ignored) {}
            }
            TestSupport.respond(ex, 500, "application/json", "{\"detail\":\"boom\"}");
        });
        python.start();

        testKit = ActorTestKit.create(TestSupport.config("""
            omniai.python.base-url = "%s"
            omniai.python.timeout-seconds = 30
            omniai.gate { permits = 1, max-queue = 1, max-queue-wait = 30 seconds, lease-timeout = 60 seconds }
            omniai.benchmark { max-retries = 0, retry-backoff = 50 ms }
            """.formatted(TestSupport.baseUrl(python))));
        var system = testKit.system();
        var database = TestSupport.freshDatabase();
        var gate = testKit.spawn(InferenceGateActor.create(), "gate");
        var coordinator = testKit.spawn(CoordinatorActor.create(
            gate, new ConversationRepository(database, Runnable::run)), "coordinator");
        var benchmarks = testKit.spawn(BenchmarkCoordinatorActor.create(
            new PythonBenchmarkClient(TestSupport.baseUrl(python), 30),
            new BenchmarkRepository(database), gate), "benchmarks");

        binding = Http.get(system).newServerAt("127.0.0.1", 0).bind(Directives.concat(
            new ChatRoutes(system, coordinator).routes(),
            new BenchmarkRoutes(system, benchmarks).routes(),
            new InsightRoutes(system, coordinator).routes(),
            new MetricsRoutes(system, coordinator).routes()
        )).toCompletableFuture().get(10, TimeUnit.SECONDS);
        base = "http://127.0.0.1:" + binding.localAddress().getPort();
    }

    @AfterAll
    static void stop() throws Exception {
        release.countDown();
        binding.unbind().toCompletableFuture().get(5, TimeUnit.SECONDS);
        testKit.shutdownTestKit();
        python.stop(0);
    }

    private static CompletableFuture<HttpResponse<String>> post(String path, String json) {
        return http.sendAsync(HttpRequest.newBuilder(URI.create(base + path))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json)).build(),
            HttpResponse.BodyHandlers.ofString());
    }

    private static String chat(String session, String message) {
        return "{\"sessionId\":\"%s\",\"message\":\"%s\",\"quantization\":\"INT4\",\"max_tokens\":16}"
            .formatted(session, message);
    }

    @Test
    void pythonErrorsBecome502AndAreCountedAsFailures() throws Exception {
        assertEquals(502, post("/api/v1/chat", chat("f1", "hi")).get().statusCode());
        assertEquals(502, post("/api/v1/chat/stream", chat("f2", "hi")).get().statusCode());
        assertEquals(502, post("/api/v1/insights",
            "{\"statistics\":{\"rows\":1},\"question\":\"q\"}").get().statusCode());

        var metrics = mapper.readTree(http.send(HttpRequest.newBuilder(
            URI.create(base + "/api/v1/metrics")).build(), HttpResponse.BodyHandlers.ofString()).body());
        assertTrue(metrics.path("failedRequests").asInt() >= 3);
    }

    @Test
    void failedBenchmarkRunsAreRecordedAndTheBenchmarkStillCompletes() throws Exception {
        var start = post("/api/v1/benchmarks", """
            {"name":"fails","quantizations":["INT4"],"prompts":["p"],"repetitions":1,
             "warmupRuns":0,"temperature":0.2,"maxTokens":16}""").get();
        assertEquals(202, start.statusCode());
        var json = mapper.readTree(start.body());
        String id = json.path("id").asText(json.path("experiment").path("id").asText());

        String status = "";
        com.fasterxml.jackson.databind.JsonNode body = null;
        for (int i = 0; i < 100 && !status.equals("completed"); i++) {
            body = mapper.readTree(http.send(HttpRequest.newBuilder(
                URI.create(base + "/api/v1/benchmarks/" + id)).build(),
                HttpResponse.BodyHandlers.ofString()).body());
            body = body.has("experiment") ? body.path("experiment") : body;
            status = body.path("status").asText();
            Thread.sleep(50);
        }
        assertEquals("completed", status);
        assertEquals("failed", body.path("runs").get(0).path("status").asText());
    }

    @Test
    void busySessionGets409AndAFullGateGets503() throws Exception {
        // Holds the only permit until released
        var holding = post("/api/v1/chat", chat("busy", "hold"));
        Thread.sleep(300);

        assertEquals(409, post("/api/v1/chat", chat("busy", "second")).get().statusCode());

        var queued = post("/api/v1/chat", chat("other", "queued"));   // fills the queue (1)
        Thread.sleep(200);
        assertEquals(503, post("/api/v1/chat", chat("third", "overflow")).get().statusCode());

        List<HttpResponse<String>> done = new ArrayList<>();
        release.countDown();
        done.add(holding.get(10, TimeUnit.SECONDS));
        done.add(queued.get(10, TimeUnit.SECONDS));
        assertTrue(done.stream().allMatch(r -> r.statusCode() == 502));
    }
}
