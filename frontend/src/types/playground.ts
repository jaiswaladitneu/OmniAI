export type Quantization = "FP16" | "INT8" | "INT4";

export type RetrievalMode =
  | "none"
  | "vector"
  | "bm25"
  | "hybrid"
  | "rerank";

export interface ModelConfig {
  model: string;
  quantization: Quantization;
  temperature: number;
  maxTokens: number;
  retrieval: RetrievalMode;
}

export interface Message {
  id: string;
  role: "user" | "assistant";
  content: string;
  timestamp: string;
}

export interface InferenceMetrics {
  latency: number | null;
  ttft: number | null;
  tokensPerSecond: number | null;
  retrievalLatency: number | null;
  promptTokens: number | null;
  completionTokens: number | null;
  memoryUsage: number | null;
}