package com.omniai.services;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.core.type.TypeReference;

import com.omniai.models.BenchmarkModels.BenchmarkRun;
import com.omniai.models.BenchmarkModels.BenchmarkRunRequest;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

public class PythonBenchmarkClient {

    private final String baseUrl;
    private final int timeoutSeconds;
    private final HttpClient httpClient;
    private final ObjectMapper objectMapper;

    public PythonBenchmarkClient(
        String baseUrl,
        int timeoutSeconds
    ) {

        this.baseUrl = baseUrl;
        this.timeoutSeconds = timeoutSeconds;

        this.objectMapper = new ObjectMapper();

        this.httpClient = HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(Duration.ofSeconds(10))
            .build();
    }

    // Execute one benchmark run through Python
    public CompletableFuture<BenchmarkRun> executeRun(
        BenchmarkRunRequest benchmarkRequest
    ) {

        try {

            // Convert Java record into JSON
            String requestBody =
                objectMapper.writeValueAsString(
                    benchmarkRequest
                );

            HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(
                    baseUrl + "/api/v1/benchmarks/run"
                ))
                .timeout(Duration.ofSeconds(timeoutSeconds))
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .POST(
                    HttpRequest.BodyPublishers.ofString(
                        requestBody,
                        StandardCharsets.UTF_8
                    )
                )
                .build();

            // Execute asynchronously without blocking Akka
            return httpClient.sendAsync(
                request,
                HttpResponse.BodyHandlers.ofString()
            ).thenApply(response -> {

                validateResponse(response);

                try {

                    return objectMapper.readValue(
                        response.body(),
                        BenchmarkRun.class
                    );

                } catch (Exception error) {

                    throw new CompletionException(error);
                }
            });

        } catch (Exception error) {

            return CompletableFuture.failedFuture(error);
        }
    }

    // Retrieve actual model storage sizes from Python
    public CompletableFuture<Map<String, Double>>
        getModelSizes() {

        HttpRequest request = HttpRequest.newBuilder()
            .uri(URI.create(
                baseUrl + "/api/v1/benchmarks/model-sizes"
            ))
            .timeout(Duration.ofSeconds(15))
            .header("Accept", "application/json")
            .GET()
            .build();

        return httpClient.sendAsync(
            request,
            HttpResponse.BodyHandlers.ofString()
        ).thenApply(response -> {

            validateResponse(response);

            try {

                var root = objectMapper.readTree(
                    response.body()
                );

                return objectMapper.convertValue(
                    root.get("modelSizes"),
                    new TypeReference<Map<String, Double>>() {}
                );

            } catch (Exception error) {

                throw new CompletionException(error);
            }
        });
    }

    // Validate Python HTTP response
    private void validateResponse(
        HttpResponse<String> response
    ) {

        if (
            response.statusCode() < 200 ||
            response.statusCode() >= 300
        ) {

            throw new RuntimeException(
                "Python benchmark API returned HTTP "
                + response.statusCode()
                + ": "
                + response.body()
            );
        }
    }
}