package com.omniai.api;

import akka.actor.testkit.typed.javadsl.ActorTestKit;
import akka.http.javadsl.Http;
import akka.http.javadsl.ServerBinding;
import akka.http.javadsl.server.Directives;
import akka.http.javadsl.server.Route;

import com.fasterxml.jackson.databind.JsonNode;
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
import java.time.Instant;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/**
 * End-to-end over real HTTP: every Akka route, the actors behind them and
 * SQLite, with only the Python service replaced by a stub.
 */
class ApiIntegrationTest {

    private static final ObjectMapper mapper = new ObjectMapper();
    private static final HttpClient http = HttpClient.newHttpClient();
    private static final CopyOnWriteArrayList<JsonNode> pythonRequests = new CopyOnWriteArrayList<>();

    private static HttpServer python;
    private static ActorTestKit testKit;
    private static ServerBinding binding;
    private static String base;

    @BeforeAll
    static void start() throws Exception {
        python = TestSupport.server();
        python.createContext("/api/v1/chat", ex -> {
            JsonNode request = mapper.readTree(TestSupport.body(ex));
            pythonRequests.add(request);
            int messages = request.path("messages").size();
            String answer = "answer seeing " + messages + " messages";
            String done = """
                {"type":"done","id":"x","model":"qwen2.5:1.5b","quantization":"INT4",
                 "message":{"role":"assistant","content":"%s"},
                 "metrics":{"latency_ms":5,"ttft_ms":1,"tokens_per_second":10,"prompt_tokens":1,
                  "completion_tokens":1,"total_tokens":2,"model_load_ms":0,"generation_ms":1,
                  "prompt_evaluation_ms":1},"created_at":"now"}""".formatted(answer)
                .replace("\n", "");
            if (ex.getRequestURI().getPath().endsWith("/stream")) {
                TestSupport.respond(ex, 200, "application/x-ndjson",
                    "{\"type\":\"token\",\"id\":\"x\",\"content\":\"ans\",\"ttft_ms\":1}\n" + done + "\n");
            } else {
                TestSupport.respond(ex, 200, "application/json",
                    done.replace("\"type\":\"done\",", ""));
            }
        });
        python.createContext("/api/v1/benchmarks/model-sizes", ex ->
            TestSupport.respond(ex, 200, "application/json", "{\"modelSizes\":{}}"));
        python.createContext("/api/v1/benchmarks/run", ex -> {
            JsonNode request = mapper.readTree(TestSupport.body(ex));
            TestSupport.respond(ex, 200, "application/json", """
                {"id":"r","model":"qwen2.5:1.5b","quantization":"%s","prompt":"p","response":"ok",
                 "repetition":1,"isWarmup":false,"metrics":{"latencyMs":10.0,"ttftMs":1.0,"tpotMs":1.0,
                 "tokensPerSecond":10.0,"promptTokens":1,"completionTokens":5,"modelLoadMs":0.0,
                 "generationMs":5.0,"promptEvaluationMs":1.0,"memoryUsageMb":null},
                 "status":"completed","error":null,"timestamp":"%s"}"""
                .formatted(request.path("quantization").asText(), Instant.now()));
        });
        python.start();

        testKit = ActorTestKit.create(TestSupport.config("""
            omniai.python.base-url = "%s"
            omniai.python.timeout-seconds = 30
            """.formatted(TestSupport.baseUrl(python))));
        var system = testKit.system();

        var database = TestSupport.freshDatabase();
        var gate = testKit.spawn(InferenceGateActor.create(), "gate");
        var coordinator = testKit.spawn(CoordinatorActor.create(
            gate, new ConversationRepository(database, Runnable::run)), "coordinator");
        var benchmarks = testKit.spawn(BenchmarkCoordinatorActor.create(
            new PythonBenchmarkClient(TestSupport.baseUrl(python), 30),
            new BenchmarkRepository(database), gate), "benchmarks");

        Route routes = Directives.concat(
            new HealthRoutes().routes(),
            new ChatRoutes(system, coordinator).routes(),
            new MetricsRoutes(system, coordinator).routes(),
            new ClusterRoutes(system).routes(),
            new BenchmarkRoutes(system, benchmarks).routes(),
            new CoordinationRoutes(system, coordinator, gate, benchmarks).routes(),
            new InsightRoutes(system, coordinator).routes()
        );
        binding = Http.get(system).newServerAt("127.0.0.1", 0).bind(routes)
            .toCompletableFuture().get(10, TimeUnit.SECONDS);
        base = "http://127.0.0.1:" + binding.localAddress().getPort();
    }

    @AfterAll
    static void stop() throws Exception {
        binding.unbind().toCompletableFuture().get(5, TimeUnit.SECONDS);
        testKit.shutdownTestKit();
        python.stop(0);
    }

    private static HttpResponse<String> send(String method, String path, String json) throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(base + path))
            .header("Content-Type", "application/json");
        request.method(method, json == null
            ? HttpRequest.BodyPublishers.noBody()
            : HttpRequest.BodyPublishers.ofString(json));
        return http.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private static String chatBody(String session, String message) {
        return """
            {"sessionId":"%s","message":"%s","quantization":"INT4","temperature":0.3,"max_tokens":64}"""
            .formatted(session, message);
    }

    @Test
    void chatKeepsHistoryInAkkaAndClearsIt() throws Exception {
        String session = "it-chat";

        var first = send("POST", "/api/v1/chat", chatBody(session, "hello"));
        assertEquals(200, first.statusCode());
        assertEquals("answer seeing 1 messages",
            mapper.readTree(first.body()).path("message").path("content").asText());

        // The client sent one message; Akka added the stored turn
        var second = send("POST", "/api/v1/chat", chatBody(session, "again"));
        assertEquals("answer seeing 3 messages",
            mapper.readTree(second.body()).path("message").path("content").asText());

        var history = mapper.readTree(send("GET", "/api/v1/chat/sessions/" + session, null).body());
        assertEquals(4, history.path("messages").size());

        assertEquals(204, send("DELETE", "/api/v1/chat/sessions/" + session, null).statusCode());
        history = mapper.readTree(send("GET", "/api/v1/chat/sessions/" + session, null).body());
        assertEquals(0, history.path("messages").size());
    }

    @Test
    void streamingRelaysEventsAndStoresTheTurn() throws Exception {
        String session = "it-stream";
        var response = send("POST", "/api/v1/chat/stream", chatBody(session, "stream please"));
        assertEquals(200, response.statusCode());
        assertTrue(response.body().contains("\"type\":\"token\""));
        assertTrue(response.body().contains("\"type\":\"done\""));

        JsonNode history = null;
        for (int i = 0; i < 50; i++) {
            history = mapper.readTree(send("GET", "/api/v1/chat/sessions/" + session, null).body());
            if (history.path("messages").size() == 2 && !history.path("busy").asBoolean()) break;
            Thread.sleep(50);
        }
        assertEquals(2, history.path("messages").size());
    }

    @Test
    void rejectsInvalidChatRequests() throws Exception {
        assertEquals(400, send("POST", "/api/v1/chat", "not json").statusCode());
        assertEquals(400, send("POST", "/api/v1/chat",
            chatBody("bad session id!", "hi")).statusCode());
        assertEquals(400, send("POST", "/api/v1/chat", chatBody("ok", "")).statusCode());
        assertEquals(400, send("POST", "/api/v1/chat",
            "{\"sessionId\":\"a\",\"message\":\"hi\",\"quantization\":\"FP32\"}").statusCode());
        assertEquals(400, send("GET", "/api/v1/chat/sessions/bad!id", null).statusCode());
        assertEquals(400, send("DELETE", "/api/v1/chat/sessions/bad!id", null).statusCode());
    }

    @Test
    void insightsAreAnsweredFromStatisticsBuiltIntoThePromptByAkka() throws Exception {
        var response = send("POST", "/api/v1/insights", """
            {"datasetName":"sales.csv","statistics":{"rows":120,"columns":[{"name":"revenue","mean":42.5}]},
             "question":"What is the average revenue?"}""");
        assertEquals(200, response.statusCode());
        assertTrue(mapper.readTree(response.body()).path("answer").asText().startsWith("answer"));

        JsonNode prompt = pythonRequests.get(pythonRequests.size() - 1);
        assertEquals("system", prompt.path("messages").get(0).path("role").asText());
        String user = prompt.path("messages").get(1).path("content").asText();
        assertTrue(user.contains("sales.csv") && user.contains("42.5")
            && user.contains("What is the average revenue?"));

        assertEquals(400, send("POST", "/api/v1/insights", "{\"question\":\"\"}").statusCode());
        assertEquals(400, send("POST", "/api/v1/insights",
            "{\"question\":\"q\",\"statistics\":[1]}").statusCode());
        assertEquals(400, send("POST", "/api/v1/insights", "{oops").statusCode());
    }

    @Test
    void benchmarkLifecycleOverHttp() throws Exception {
        var start = send("POST", "/api/v1/benchmarks", """
            {"name":"api","quantizations":["INT4"],"prompts":["p"],"repetitions":1,
             "warmupRuns":0,"temperature":0.2,"maxTokens":32}""");
        assertEquals(202, start.statusCode());
        String id = mapper.readTree(start.body()).path("id").asText(
            mapper.readTree(start.body()).path("experiment").path("id").asText());

        String status = "";
        for (int i = 0; i < 100 && !status.equals("completed"); i++) {
            JsonNode body = mapper.readTree(send("GET", "/api/v1/benchmarks/" + id, null).body());
            status = body.path("status").asText(body.path("experiment").path("status").asText());
            Thread.sleep(50);
        }
        assertEquals("completed", status);

        assertEquals(200, send("GET", "/api/v1/benchmarks", null).statusCode());
        assertEquals(404, send("GET", "/api/v1/benchmarks/nope", null).statusCode());
        assertEquals(409, send("POST", "/api/v1/benchmarks/" + id + "/cancel", null).statusCode());
        assertEquals(200, send("DELETE", "/api/v1/benchmarks/" + id, null).statusCode());
        assertEquals(404, send("DELETE", "/api/v1/benchmarks/" + id, null).statusCode());
        assertEquals(400, send("POST", "/api/v1/benchmarks", """
            {"name":"","quantizations":["INT4"],"prompts":["p"],"repetitions":1,
             "warmupRuns":0,"temperature":0.2,"maxTokens":32}""").statusCode());
    }

    @Test
    void coordinationMetricsClusterAndHealthEndpoints() throws Exception {
        JsonNode coordination = mapper.readTree(send("GET", "/api/v1/coordination", null).body());
        assertEquals(2, coordination.path("gate").path("permits").asInt());
        assertTrue(coordination.has("chat"));
        assertTrue(coordination.path("chat").has("liveSessions"));

        assertEquals(200, send("GET", "/api/v1/metrics", null).statusCode());
        assertEquals(200, send("GET", "/api/v1/cluster", null).statusCode());
        assertEquals(200, send("GET", "/health", null).statusCode());
    }
}
