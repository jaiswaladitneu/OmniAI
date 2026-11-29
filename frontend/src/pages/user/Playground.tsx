import { useState } from "react";
import { sendChatMessage } from "../../services/chatService";

import ModelSelector from "../../components/playground/ModelSelector";
import ChatPanel from "../../components/playground/ChatPanel";
import ConfigurationPanel from "../../components/playground/ConfigurationPanel";
import MetricsPanel from "../../components/playground/MetricsPanel";

import type {
  ModelConfig,
  Message,
  InferenceMetrics,
} from "../../types/playground";

import "../../styles/playground.css";

const initialConfig: ModelConfig = {
  model: "qwen2.5:1.5b",
  quantization: "INT4",
  temperature: 0.3,
  maxTokens: 1024,
  retrieval: "none",
};

const initialMetrics: InferenceMetrics = {
  latency: null,
  ttft: null,
  tokensPerSecond: null,
  retrievalLatency: null,
  promptTokens: null,
  completionTokens: null,
  memoryUsage: null,
};

export default function Playground() {

  const [config, setConfig] =
    useState<ModelConfig>(initialConfig);

  const [messages, setMessages] =
    useState<Message[]>([]);

  const [metrics, setMetrics] =
    useState<InferenceMetrics>(initialMetrics);

  const [isLoading, setIsLoading] =
    useState(false);

  const [error, setError] =
    useState<string | null>(null);

  const handleSend = async (
    content: string,
    files: File[] = []
  ) => {

    if (!content.trim() || isLoading) return;

    if (files.length > 0) {
      setError("File processing is not connected yet.");
      return;
    }

    if (config.retrieval !== "none") {
      setError("RAG retrieval is not connected yet.");
      return;
    }

    setError(null);
    setMetrics(initialMetrics);

    const userMessage: Message = {
      id: crypto.randomUUID(),
      role: "user",
      content: content.trim(),
      timestamp: new Date().toISOString(),
    };

    const updatedMessages = [
      ...messages,
      userMessage,
    ];

    setMessages(updatedMessages);
    setIsLoading(true);

    try {

      const response = await sendChatMessage(
        updatedMessages,
        config
      );

      const assistantMessage: Message = {
        id: response.id,
        role: "assistant",
        content: response.message.content,
        timestamp: response.created_at,
      };

      setMessages([
        ...updatedMessages,
        assistantMessage,
      ]);

      setMetrics({
        latency: response.metrics.latency_ms,
        ttft: response.metrics.ttft_ms,
        tokensPerSecond: response.metrics.tokens_per_second,
        retrievalLatency: null,
        promptTokens: response.metrics.prompt_tokens,
        completionTokens: response.metrics.completion_tokens,
        memoryUsage: null,
      });

    } catch (err) {

      console.error("Inference failed:", err);

      setError(
        "Unable to generate a response. Please check the backend connection."
      );

    } finally {

      setIsLoading(false);

    }
  };

  const handleClear = () => {

    if (isLoading) return;

    setMessages([]);
    setMetrics(initialMetrics);
    setError(null);

  };

  return (
    <div className="playground">

      <div className="page-heading">
        <h1>AI Playground</h1>

        <p>
          Experiment with language models, retrieval
          strategies and inference configurations.
        </p>
      </div>

      <ModelSelector
        config={config}
        onChange={setConfig}
      />

      <div className="playground-grid">

        <ChatPanel
          messages={messages}
          onSend={handleSend}
          onClear={handleClear}
          isLoading={isLoading}
          error={error}
        />

        <aside className="playground-settings">

          <ConfigurationPanel
            config={config}
            onChange={setConfig}
          />

          <MetricsPanel metrics={metrics} />

        </aside>

      </div>

    </div>
  );
}