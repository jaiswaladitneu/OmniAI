import axios from "axios";

import type {
  Message,
  ModelConfig
} from "../types/playground";

const api = axios.create({
  baseURL: import.meta.env.VITE_API_BASE_URL
    || "http://127.0.0.1:8000",

  timeout: 200000,

  headers: {
    "Content-Type": "application/json"
  }
});

export interface ChatAPIResponse {
  id: string;
  model: string;
  quantization: string;

  message: {
    role: "assistant";
    content: string;
  };

  metrics: {
    latency_ms: number;
    ttft_ms: number | null;
    tokens_per_second: number;
    prompt_tokens: number;
    completion_tokens: number;
    total_tokens: number;
    model_load_ms: number;
    generation_ms: number;
    prompt_evaluation_ms: number;
  };

  created_at: string;
}

export async function sendChatMessage(
  messages: Message[],
  config: ModelConfig
): Promise<ChatAPIResponse> {

  const response = await api.post<ChatAPIResponse>(
    "/api/v1/chat",
    {
      messages: messages.map((message) => ({
        role: message.role,
        content: message.content
      })),

      quantization: config.quantization,

      temperature: config.temperature,

      max_tokens: config.maxTokens
    }
  );

  return response.data;
}

export async function checkBackendHealth() {
  const response = await api.get("/health");

  return response.data;
}