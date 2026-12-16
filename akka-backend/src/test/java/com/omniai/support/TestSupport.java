package com.omniai.support;

import com.omniai.database.DatabaseManager;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.Executors;

/** Helpers shared by the tests: a throwaway SQLite file and a stub Python server. */
public final class TestSupport {

    private TestSupport() {}

    /** Test config on top of application.conf: random remoting port, no seed nodes. */
    public static com.typesafe.config.Config config(String overrides) {
        return com.typesafe.config.ConfigFactory.parseString(overrides + """

            akka.remote.artery.canonical.port = 0
            akka.cluster.seed-nodes = []
            akka.loglevel = WARNING
            """).withFallback(com.typesafe.config.ConfigFactory.load());
    }

    public static DatabaseManager freshDatabase() {
        try {
            Path dir = Files.createTempDirectory("omniai-test");
            DatabaseManager db = new DatabaseManager("jdbc:sqlite:" + dir.resolve("test.db"));
            db.initialize();
            return db;
        } catch (Exception error) {
            throw new IllegalStateException(error);
        }
    }

    public static HttpServer server() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.setExecutor(Executors.newCachedThreadPool());
            return server;
        } catch (IOException error) {
            throw new IllegalStateException(error);
        }
    }

    public static String baseUrl(HttpServer server) {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    public static String body(HttpExchange exchange) throws IOException {
        return new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
    }

    public static void respond(HttpExchange exchange, int status, String contentType, String body)
        throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", contentType);
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }
}
