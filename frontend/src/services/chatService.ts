// Import Axios for non-streaming HTTP requests
import axios from "axios";

// Import frontend data types
import type {
  ModelConfig
} from "../types/playground";

// Retrieve the backend URL from environment configuration
const BASE_URL =
  import.meta.env.VITE_API_BASE_URL
  || "http://127.0.0.1:8080";

// Create a reusable Axios client
const api = axios.create({

  // Configure the backend URL
  baseURL: BASE_URL,

  // Configure request timeout
  timeout: 200000,

  // Specify JSON request format
  headers: {
    "Content-Type": "application/json"
  }
});

// Define the complete API response structure
export interface ChatAPIResponse {

  // Unique response identifier
  id: string;

  // Selected model name
  model: string;

  // Selected quantization level
  quantization: string;

  // Generated assistant message
  message: {
    role: "assistant";
    content: string;
  };

  // Inference performance metrics
  metrics: {

    // Total inference latency
    latency_ms: number;

    // Time to First Token
    ttft_ms: number | null;

    // Time Per Output Token
    tpot_ms?: number | null;

    // Generation throughput
    tokens_per_second: number;

    // Number of input tokens
    prompt_tokens: number;

    // Number of generated tokens
    completion_tokens: number;

    // Total input and output tokens
    total_tokens: number;

    // Model loading duration
    model_load_ms: number;

    // Token generation duration
    generation_ms: number;

    // Prompt processing duration
    prompt_evaluation_ms: number;
  };

  // Response creation timestamp
  created_at: string;
}

// Define a streaming token event
export interface StreamTokenEvent {

  type: "token";

  // Unique response identifier
  id: string;

  // Newly generated text chunk
  content: string;

  // Time to First Token
  ttft_ms: number | null;
}

// Define the final streaming response
export interface StreamDoneEvent
  extends ChatAPIResponse {

  type: "done";
}

// Define a streaming error event
export interface StreamErrorEvent {

  type: "error";

  message: string;
}

// Combine all supported streaming event types
export type StreamEvent =
  | StreamTokenEvent
  | StreamDoneEvent
  | StreamErrorEvent;

// Existing non-streaming inference method
export async function sendChatMessage(
  sessionId: string,
  content: string,
  config: ModelConfig
): Promise<ChatAPIResponse> {

  // Send a POST request to the existing endpoint
  const response = await api.post<ChatAPIResponse>(
    "/api/v1/chat",
    {

      // Akka keeps the history for this session
      sessionId,

      // Only the newest user message is sent
      message: content,

      // Send selected quantization
      quantization: config.quantization,

      // Send selected temperature
      temperature: config.temperature,

      // Send maximum output tokens
      max_tokens: config.maxTokens
    }
  );

  // Return the complete response
  return response.data;
}

// NEW: Streaming inference method
export async function streamChatMessage(

  // Chat session identifier (history is held by Akka)
  sessionId: string,

  // Newest user message
  content: string,

  // Selected inference configuration
  config: ModelConfig,

  // Callback executed for each generated chunk
  onToken: (event: StreamTokenEvent) => void,

  // Optional signal for cancelling the request
  signal?: AbortSignal

): Promise<ChatAPIResponse> {

  // Send a streaming HTTP request
  const response = await fetch(
    `${BASE_URL}/api/v1/chat/stream`,
    {

      // Specify HTTP method
      method: "POST",

      // Configure request headers
      headers: {
        "Content-Type": "application/json",
        "Accept": "application/x-ndjson, text/plain"
      },

      // Convert request payload into JSON
      body: JSON.stringify({

        sessionId,
        message: content,

        // Configure quantization
        quantization: config.quantization,

        // Configure temperature
        temperature: config.temperature,

        // Configure maximum output tokens
        max_tokens: config.maxTokens
      }),

      // Allow request cancellation
      signal
    }
  );

  // Check whether the HTTP request succeeded
  if (!response.ok) {

    if (response.status === 409) {
      throw new Error(
        "A response is still being generated for this chat."
      );
    }

    if (response.status === 503) {
      throw new Error(
        "The server is busy. Please try again in a moment."
      );
    }

    throw new Error(
      `Streaming request failed: ${response.status}`
    );
  }

  // Check whether the response contains a readable stream
  if (!response.body) {

    throw new Error(
      "Streaming response body is unavailable"
    );
  }

  // Create a reader for incoming binary chunks
  const reader = response.body.getReader();

  // Create a UTF-8 decoder
  const decoder = new TextDecoder("utf-8");

  // Store incomplete JSON lines
  let buffer = "";

  // Store the final completed response
  let finalResponse: ChatAPIResponse | null = null;

  // Process one complete NDJSON event
  function processLine(line: string) {

    // Ignore empty lines
    if (!line.trim()) {
      return;
    }

    // Convert JSON text into a streaming event
    const event = JSON.parse(line) as StreamEvent;

    // Handle generated text chunks
    if (event.type === "token") {

      // Forward the chunk to the React component
      onToken(event);
    }

    // Handle completed inference
    else if (event.type === "done") {

      // Store the final response and metrics
      finalResponse = event;
    }

    // Handle streaming inference errors
    else if (event.type === "error") {

      // Stop processing and report the error
      throw new Error(event.message);
    }

    // Reject unsupported event types
    else {
      throw new Error("Unknown streaming event");
    }
  }

  try {

    // Continue reading until the stream finishes
    while (true) {

      // Wait for the next network chunk
      const { done, value } = await reader.read();

      // Exit when no more data is available
      if (done) {
        break;
      }

      // Decode binary data into text
      // Preserve incomplete UTF-8 characters
      buffer += decoder.decode(value, {
        stream: true
      });

      // Split buffered text into JSON lines
      const lines = buffer.split("\n");

      // Preserve the potentially incomplete last line
      buffer = lines.pop() || "";

      // Process every complete JSON line
      for (const line of lines) {
        processLine(line);
      }
    }

    // Flush remaining decoder content
    buffer += decoder.decode();

    // Process any remaining JSON content
    if (buffer.trim()) {
      processLine(buffer);
    }

    // Verify that inference completed successfully
    if (!finalResponse) {

      throw new Error(
        "Stream ended before inference completed"
      );
    }

    // Return the complete response and final metrics
    return finalResponse;

  } finally {

    // Cancel any remaining stream data
    await reader.cancel().catch(() => {});

    // Release the reader
    reader.releaseLock();
  }
}

// Check backend health
export async function checkBackendHealth() {

  // Send a GET request to the health endpoint
  const response = await api.get("/health");

  // Return the backend health information
  return response.data;
}

// Clear the conversation history held by Akka
export async function resetChatSession(
  sessionId: string
): Promise<void> {
  await api.delete(`/api/v1/chat/sessions/${sessionId}`);
}


export interface StoredChatMessage {
  role: "user" | "assistant";
  content: string;
}

// Read the conversation that Akka holds for a session
export async function getChatHistory(
  sessionId: string,
  signal?: AbortSignal
): Promise<StoredChatMessage[]> {
  const response = await api.get<{
    messages: StoredChatMessage[];
  }>(`/api/v1/chat/sessions/${sessionId}`, { signal });

  return response.data.messages;
}
