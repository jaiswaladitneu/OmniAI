from typing import Literal
from pydantic import BaseModel, Field


class ChatMessage(BaseModel):
    role: Literal["system", "user", "assistant"]
    content: str


class ChatRequest(BaseModel):
    messages: list[ChatMessage] = Field(min_length=1)

    quantization: Literal[
        "FP16", "INT8", "INT4"
    ] = "INT4"

    temperature: float = Field(
        default=0.3,
        ge=0,
        le=1
    )

    max_tokens: int = Field(
        default=1024,
        ge=1,
        le=4096
    )


class InferenceMetrics(BaseModel):
    latency_ms: float
    ttft_ms: float | None = None
    tokens_per_second: float
    prompt_tokens: int
    completion_tokens: int
    total_tokens: int
    model_load_ms: float
    generation_ms: float
    prompt_evaluation_ms: float


class ChatResponse(BaseModel):
    id: str
    model: str
    quantization: str
    message: ChatMessage
    metrics: InferenceMetrics
    created_at: str