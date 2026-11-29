import time
import uuid

from datetime import datetime, timezone

from app.core.config import MODEL_REGISTRY

from app.models.chat import (
    ChatRequest,
    ChatResponse,
    ChatMessage
)

from app.services.ollama_service import ollama_service
from app.utils.metrics import calculate_metrics


class InferenceService:

    async def generate_response(
        self,
        request: ChatRequest
    ) -> ChatResponse:

        model = MODEL_REGISTRY[request.quantization]

        messages = [
            message.model_dump()
            for message in request.messages
        ]

        start_time = time.perf_counter()

        response = await ollama_service.chat(
            model=model,
            messages=messages,
            temperature=request.temperature,
            max_tokens=request.max_tokens
        )

        latency_ms = (
            time.perf_counter() - start_time
        ) * 1000

        metrics = calculate_metrics(
            response,
            latency_ms
        )

        return ChatResponse(
            id=str(uuid.uuid4()),

            model=model,

            quantization=request.quantization,

            message=ChatMessage(
                role="assistant",
                content=response["message"]["content"]
            ),

            metrics=metrics,

            created_at=datetime.now(
                timezone.utc
            ).isoformat()
        )


inference_service = InferenceService()