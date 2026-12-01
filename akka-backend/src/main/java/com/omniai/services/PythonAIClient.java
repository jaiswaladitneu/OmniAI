package com.omniai.services;

// Import URI for constructing API URLs
import java.net.URI;

// Import HTTP client components
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

// Import ByteBuffer for receiving streamed binary data
import java.nio.ByteBuffer;

// Import UTF-8 character encoding
import java.nio.charset.StandardCharsets;

// Import Duration for configuring timeouts
import java.time.Duration;

// Import List for groups of streamed byte buffers
import java.util.List;

// Import CompletableFuture for asynchronous operations
import java.util.concurrent.CompletableFuture;

// Import Flow for reactive streaming
import java.util.concurrent.Flow;


public class PythonAIClient {

    // Reusable HTTP client
    private final HttpClient httpClient;

    // Python FastAPI server URL
    private final String baseUrl;

    // Configured request timeout
    private final Duration timeout;

    // Constructor
    public PythonAIClient(
            String baseUrl,
            int timeoutSeconds
    ) {

        // Store Python server URL
        this.baseUrl = baseUrl;

        // Convert timeout seconds into Duration
        this.timeout = Duration.ofSeconds(timeoutSeconds);

        // Initialize HTTP client
        this.httpClient = HttpClient.newBuilder()

                // Use HTTP 1.1
                .version(HttpClient.Version.HTTP_1_1)

                // Set connection timeout
                .connectTimeout(Duration.ofSeconds(10))

                // Build the client
                .build();
    }

    // Existing non-streaming chat method
    public CompletableFuture<String> chat(
            String requestBody
    ) {

        // Validate the incoming request body
        if (requestBody == null || requestBody.isBlank()) {

            // Return a failed asynchronous result
            return CompletableFuture.failedFuture(
                new IllegalArgumentException(
                    "Request body cannot be empty"
                )
            );
        }

        // Log the outgoing request size
        System.out.println(
            "Outgoing JSON body size: "
            + requestBody.getBytes(StandardCharsets.UTF_8).length
            + " bytes"
        );

        // Construct the HTTP request
        HttpRequest request = HttpRequest.newBuilder()

                // Target the non-streaming endpoint
                .uri(URI.create(baseUrl + "/api/v1/chat"))

                // Use HTTP 1.1
                .version(HttpClient.Version.HTTP_1_1)

                // Configure request timeout
                .timeout(timeout)

                // Specify JSON request format
                .header("Content-Type", "application/json")

                // Expect a complete JSON response
                .header("Accept", "application/json")

                // Attach the request body
                .POST(
                    HttpRequest.BodyPublishers.ofString(
                        requestBody,
                        StandardCharsets.UTF_8
                    )
                )

                // Build the request
                .build();

        // Send the request asynchronously
        return httpClient.sendAsync(
                request,

                // Receive the complete response as a string
                HttpResponse.BodyHandlers.ofString()

        // Validate the HTTP response
        ).thenApply(this::validateResponse);
    }

    // New streaming chat method
    public CompletableFuture<
            HttpResponse<Flow.Publisher<List<ByteBuffer>>>
    > streamChat(String requestBody) {

        // Validate the request body
        if (requestBody == null || requestBody.isBlank()) {

            // Return an asynchronous failure
            return CompletableFuture.failedFuture(
                new IllegalArgumentException(
                    "Request body cannot be empty"
                )
            );
        }

        // Construct the streaming HTTP request
        HttpRequest request = HttpRequest.newBuilder()

                // Target the Python streaming endpoint
                .uri(URI.create(
                    baseUrl + "/api/v1/chat/stream"
                ))

                // Use HTTP 1.1
                .version(HttpClient.Version.HTTP_1_1)

                // Configure request timeout
                .timeout(timeout)

                // Send the request in JSON format
                .header(
                    "Content-Type",
                    "application/json"
                )

                // Expect newline-delimited JSON
                .header(
                    "Accept",
                    "application/x-ndjson"
                )

                // Attach the request body
                .POST(
                    HttpRequest.BodyPublishers.ofString(
                        requestBody,
                        StandardCharsets.UTF_8
                    )
                )

                // Build the HTTP request
                .build();

        // Send the request asynchronously
        return httpClient.sendAsync(
                request,

                // Receive response data progressively
                // instead of buffering the complete body
                HttpResponse.BodyHandlers.ofPublisher()
        );
    }

    // Check Python backend health
    public CompletableFuture<String> health() {

        // Construct the health check request
        HttpRequest request = HttpRequest.newBuilder()

                // Target the health endpoint
                .uri(URI.create(baseUrl + "/health"))

                // Set health check timeout
                .timeout(Duration.ofSeconds(15))

                // Use HTTP GET
                .GET()

                // Build the request
                .build();

        // Send the request asynchronously
        return httpClient.sendAsync(
                request,
                HttpResponse.BodyHandlers.ofString()

        // Validate the response
        ).thenApply(this::validateResponse);
    }

    // Validate non-streaming HTTP responses
    private String validateResponse(
            HttpResponse<String> response
    ) {

        // Check whether HTTP status indicates success
        if (response.statusCode() >= 200
                && response.statusCode() < 300) {

            // Return the response body
            return response.body();
        }

        // Throw an exception for unsuccessful responses
        throw new RuntimeException(
                "Python AI Service returned HTTP "
                + response.statusCode()
                + ": "
                + response.body()
        );
    }
}