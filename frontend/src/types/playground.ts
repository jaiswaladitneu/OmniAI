// Supported model quantization levels
export type Quantization = "FP16" | "INT8" | "INT4";

// Supported retrieval strategies
export type RetrievalMode =
  | "none"
  | "vector"
  | "bm25"
  | "hybrid"
  | "rerank";

// Model inference configuration
export interface ModelConfig {
  model: string;
  quantization: Quantization;
  temperature: number;
  maxTokens: number;
  retrieval: RetrievalMode;
}

// Conversation message structure
export interface Message {
  id: string;
  role: "user" | "assistant";
  content: string;
  timestamp: string;
}

// Inference performance metrics
export interface InferenceMetrics {

  // Total inference latency in milliseconds
  latency: number | null;

  // Time to First Token in milliseconds
  ttft: number | null;

  // NEW: Time Per Output Token in milliseconds
  tpot: number | null;

  // Number of generated tokens per second
  tokensPerSecond: number | null;

  // Document retrieval latency
  retrievalLatency: number | null;

  // Number of input tokens
  promptTokens: number | null;

  // Number of generated tokens
  completionTokens: number | null;

  // Runtime memory consumption
  memoryUsage: number | null;
}