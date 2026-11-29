package com.omniai.services;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;

public class PythonAIClient {

    private final HttpClient httpClient;
    private final String baseUrl;
    private final Duration timeout;

    public PythonAIClient(
            String baseUrl,
            int timeoutSeconds
    ) {
        this.baseUrl = baseUrl;
        this.timeout = Duration.ofSeconds(timeoutSeconds);

        this.httpClient = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofSeconds(10))
                .build();
    }

    public CompletableFuture<String> chat(
            String requestBody
    ) {

        if (requestBody == null || requestBody.isBlank()) {
            return CompletableFuture.failedFuture(
                new IllegalArgumentException(
                    "Request body cannot be empty"
                )
            );
        }

        System.out.println(
            "Outgoing JSON body size: "
            + requestBody.getBytes(StandardCharsets.UTF_8).length
            + " bytes"
        );

        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(baseUrl + "/api/v1/chat"))
                .version(HttpClient.Version.HTTP_1_1)
                .timeout(timeout)
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .POST(
                    HttpRequest.BodyPublishers.ofString(
                        requestBody,
                        StandardCharsets.UTF_8
                    )
                )
                .build();

        return httpClient.sendAsync(
                request,
                HttpResponse.BodyHandlers.ofString()
        ).thenApply(this::validateResponse);
    }

    public CompletableFuture<String> health() {

        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(baseUrl + "/health"))
                .timeout(Duration.ofSeconds(15))
                .GET()
                .build();

        return httpClient.sendAsync(
                request,
                HttpResponse.BodyHandlers.ofString()
        ).thenApply(this::validateResponse);
    }

    private String validateResponse(
            HttpResponse<String> response
    ) {

        if (response.statusCode() >= 200
                && response.statusCode() < 300) {

            return response.body();
        }

        throw new RuntimeException(
                "Python AI Service returned HTTP "
                + response.statusCode()
                + ": "
                + response.body()
        );
    }
}