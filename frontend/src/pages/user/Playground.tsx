// Import React hooks for managing state and references
import { useState, useRef, useEffect } from "react";

// Import the streaming inference service
import {
  streamChatMessage,
  resetChatSession,
  getChatHistory,
} from "../../services/chatService";

// Import playground UI components
import ModelSelector from "../../components/playground/ModelSelector";
import ChatPanel from "../../components/playground/ChatPanel";
import ConfigurationPanel from "../../components/playground/ConfigurationPanel";
import MetricsPanel from "../../components/playground/MetricsPanel";

// Import TypeScript data types
import type {
  ModelConfig,
  Message,
  InferenceMetrics,
} from "../../types/playground";

// Import playground styles
import "../../styles/playground.css";

// Define default model configuration
const initialConfig: ModelConfig = {
  model: "qwen2.5:1.5b",
  quantization: "INT4",
  temperature: 0.3,
  maxTokens: 1024,
  retrieval: "none",
};

// Initialize inference metrics
const initialMetrics: InferenceMetrics = {
  latency: null,
  ttft: null,

  // NEW: Time Per Output Token
  tpot: null,

  tokensPerSecond: null,
  retrievalLatency: null,
  promptTokens: null,
  completionTokens: null,
  memoryUsage: null,
};

// Define the AI Playground component
// The session id survives navigation, so the chat can be reloaded from Akka
const SESSION_KEY = "omniai.playground.sessionId";

function loadSessionId(): string {
  try {
    const saved = window.sessionStorage.getItem(SESSION_KEY);
    if (saved) return saved;
  } catch {
    // Storage blocked: fall back to a fresh session
  }
  return newSessionId();
}

function newSessionId(): string {
  const id = crypto.randomUUID();
  try {
    window.sessionStorage.setItem(SESSION_KEY, id);
  } catch {
    // Storage blocked: the chat just won't survive navigation
  }
  return id;
}

export default function Playground() {

  // Store the selected model configuration
  const [config, setConfig] =
    useState<ModelConfig>(initialConfig);

  // Store conversation history
  const [messages, setMessages] =
    useState<Message[]>([]);

  // Store inference performance metrics
  const [metrics, setMetrics] =
    useState<InferenceMetrics>(initialMetrics);

  // Track whether inference is running
  const [isLoading, setIsLoading] =
    useState(false);

  // Store inference error messages
  const [error, setError] =
    useState<string | null>(null);

  // Akka stores the conversation under this id
  const [sessionId, setSessionId] =
    useState(loadSessionId);

  // Store the active request cancellation controller
  const abortControllerRef =
    useRef<AbortController | null>(null);

  // Restore the conversation Akka holds for this session
  useEffect(() => {
    const controller = new AbortController();

    getChatHistory(sessionId, controller.signal)
      .then((stored) => {
        if (stored.length === 0) return;

        const restoredAt = new Date().toISOString();

        // Only fill an empty chat: never overwrite a message sent meanwhile
        setMessages((current) =>
          current.length > 0
            ? current
            : stored.map((message) => ({
                id: crypto.randomUUID(),
                role: message.role,
                content: message.content,
                timestamp: restoredAt,
              }))
        );
      })
      .catch(() => {
        // Backend unavailable: start with an empty chat
      });

    return () => controller.abort();
  }, [sessionId]);

  // Cancel active inference when leaving the playground
  useEffect(() => {
    return () => {
      abortControllerRef.current?.abort();
    };
  }, []);

  // Handle new user messages
  const handleSend = async (
    content: string,
    files: File[] = []
  ) => {

    // Prevent empty or simultaneous requests
    if (
      !content.trim() ||
      isLoading ||
      abortControllerRef.current
    ) return;

    // File processing is not implemented yet
    if (files.length > 0) {
      setError("File processing is not connected yet.");
      return;
    }

    // RAG retrieval is not implemented yet
    if (config.retrieval !== "none") {
      setError("RAG retrieval is not connected yet.");
      return;
    }

    // Clear previous errors
    setError(null);

    // Reset performance metrics
    setMetrics(initialMetrics);

    // Create a cancellation controller for this request
    const controller = new AbortController();

    // Store the active controller
    abortControllerRef.current = controller;

    // Create the user message
    const userMessage: Message = {

      // Generate a unique message ID
      id: crypto.randomUUID(),

      // Identify the message sender
      role: "user",

      // Store the user's input
      content: content.trim(),

      // Record the message timestamp
      timestamp: new Date().toISOString(),
    };

    // Append the new user message to conversation history
    const updatedMessages = [
      ...messages,
      userMessage,
    ];

    // Generate a temporary assistant message ID
    const assistantId = crypto.randomUUID();

    // Create an initially empty assistant message
    const assistantMessage: Message = {
      id: assistantId,
      role: "assistant",
      content: "",
      timestamp: new Date().toISOString(),
    };

    // Display the user message
    setMessages(updatedMessages);

    // Mark inference as running
    setIsLoading(true);

    // Accumulate generated response chunks
    let accumulatedContent = "";

    // Track whether the first chunk has arrived
    let firstChunkReceived = false;

    try {

      // Start streaming inference
      const response = await streamChatMessage(

        // Akka holds the history; send only the new message
        sessionId,
        userMessage.content,

        // Send selected inference configuration
        config,

        // Execute this callback for every incoming chunk
        (event) => {

          // Append newly generated text
          accumulatedContent += event.content;

          // Check whether this is the first content chunk
          if (!firstChunkReceived) {

            // Mark the first chunk as received
            firstChunkReceived = true;

            // Create the assistant message in the UI
            setMessages([
              ...updatedMessages,
              {
                ...assistantMessage,
                content: accumulatedContent,
              },
            ]);

            // Immediately display Time to First Token
            setMetrics((previous) => ({
              ...previous,
              ttft: event.ttft_ms,
            }));

          } else {

            // Capture the current accumulated text
            const currentContent = accumulatedContent;

            // Update the existing assistant message
            setMessages((previous) =>
              previous.map((message) =>
                message.id === assistantId
                  ? {
                      ...message,
                      content: currentContent,
                    }
                  : message
              )
            );
          }
        },

        // Allow the streaming request to be cancelled
        controller.signal
      );

      // Create the final assistant message
      const completedMessage: Message = {
        id: response.id,
        role: "assistant",
        content: response.message.content,
        timestamp: response.created_at,
      };

      // Replace the temporary response with the final response
      setMessages([
        ...updatedMessages,
        completedMessage,
      ]);

      // Update final inference performance metrics
      setMetrics({

        // Total inference latency
        latency: response.metrics.latency_ms,

        // Time to First Token
        ttft: response.metrics.ttft_ms,

        // NEW: Estimated Time Per Output Token
        tpot: response.metrics.tpot_ms ?? null,

        // Generation throughput
        tokensPerSecond:
          response.metrics.tokens_per_second,

        // Retrieval latency is not implemented yet
        retrievalLatency: null,

        // Number of input tokens
        promptTokens: response.metrics.prompt_tokens,

        // Number of generated tokens
        completionTokens:
          response.metrics.completion_tokens,

        // Runtime memory tracking is not implemented yet
        memoryUsage: null,
      });

    } catch (err) {

      // Remove incomplete assistant responses
      setMessages(updatedMessages);

      // Check whether the request was cancelled
      if (controller.signal.aborted) {

        setError("Generation stopped.");

      } else {

        // Log unexpected inference errors
        console.error("Streaming inference failed:", err);

        // Display the actual error message when available
        setError(
          err instanceof Error
            ? err.message
            : "Unable to generate a response."
        );
      }

    } finally {

      // Remove the completed request controller
      abortControllerRef.current = null;

      // Mark inference as finished
      setIsLoading(false);
    }
  };

  // Cancel the current streaming request
  const handleStop = () => {

    abortControllerRef.current?.abort();

  };

  // Clear conversation history
  const handleClear = () => {

    // Prevent clearing during active inference
    if (isLoading) return;

    // Drop the server-side history and start a new session
    resetChatSession(sessionId).catch(() => {});
    setSessionId(newSessionId());

    // Reset conversation messages
    setMessages([]);

    // Reset performance metrics
    setMetrics(initialMetrics);

    // Clear error messages
    setError(null);
  };

  // Render the playground interface
  return (
    <div className="playground">

      <div className="page-heading">

        <h1>AI Playground</h1>

        <p>
          Experiment with language models, retrieval
          strategies and inference configurations.
        </p>

        {/* Display cancellation button during inference */}
        {isLoading && (
          <button
            type="button"
            onClick={handleStop}
            style={{
              marginTop: "12px",
              padding: "8px 16px",
              cursor: "pointer",
            }}
          >
            Stop Generation
          </button>
        )}

      </div>

      {/* Model and quantization selection */}
      <ModelSelector
        config={config}
        onChange={setConfig}
      />

      <div className="playground-grid">

        {/* Conversation interface */}
        <ChatPanel
          messages={messages}
          onSend={handleSend}
          onClear={handleClear}
          onStop={handleStop}
          isLoading={isLoading}
          error={error}
        />

        <aside className="playground-settings">

          {/* Inference configuration */}
          <ConfigurationPanel
            config={config}
            onChange={setConfig}
          />

          {/* Inference performance dashboard */}
          <MetricsPanel metrics={metrics} />

        </aside>

      </div>

    </div>
  );
}