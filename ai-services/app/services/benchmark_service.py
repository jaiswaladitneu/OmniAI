import uuid
import logging

from datetime import datetime, timezone

import httpx

from app.core.config import settings, MODEL_REGISTRY
from app.models.chat import ChatRequest, ChatMessage
from app.models.benchmark import (
    BenchmarkRunRequest,
    BenchmarkRun,
    BenchmarkMetrics,
)
from app.services.inference_service import inference_service


logger = logging.getLogger(__name__)


class BenchmarkService:

    # Execute one benchmark inference request
    async def execute_run(
        self,
        request: BenchmarkRunRequest,
    ) -> BenchmarkRun:

        run_id = str(uuid.uuid4())

        model = MODEL_REGISTRY[request.quantization]

        timestamp = datetime.now(timezone.utc).isoformat()

        try:

            # Use identical inference settings across models
            chat_request = ChatRequest(
                messages=[
                    ChatMessage(
                        role="user",
                        content=request.prompt,
                    )
                ],
                quantization=request.quantization,
                temperature=request.temperature,
                max_tokens=request.max_tokens,
            )

            final_response = None

            # Reuse streaming inference to collect TTFT and TPOT
            async for event in (
                inference_service.generate_streaming_response(
                    chat_request
                )
            ):

                if event["type"] == "done":
                    final_response = event

                elif event["type"] == "error":
                    raise RuntimeError(
                        event.get("message", "Inference failed")
                    )

            if final_response is None:
                raise RuntimeError(
                    "Inference ended without a final response"
                )

            raw_metrics = final_response["metrics"]

            # Convert inference metrics into benchmark metrics
            metrics = BenchmarkMetrics(
                latency_ms=raw_metrics["latency_ms"],
                ttft_ms=raw_metrics.get("ttft_ms"),
                tpot_ms=raw_metrics.get("tpot_ms"),
                tokens_per_second=raw_metrics[
                    "tokens_per_second"
                ],
                prompt_tokens=raw_metrics["prompt_tokens"],
                completion_tokens=raw_metrics[
                    "completion_tokens"
                ],
                model_load_ms=raw_metrics["model_load_ms"],
                generation_ms=raw_metrics["generation_ms"],
                prompt_evaluation_ms=raw_metrics[
                    "prompt_evaluation_ms"
                ],

                # Runtime memory monitoring is not implemented yet
                memory_usage_mb=None,
            )

            return BenchmarkRun(
                id=run_id,
                model=model,
                quantization=request.quantization,
                prompt=request.prompt,
                response=final_response["message"]["content"],
                repetition=request.repetition,
                is_warmup=request.is_warmup,
                metrics=metrics,
                status="completed",
                timestamp=timestamp,
            )

        except Exception as error:

            logger.exception(
                "Benchmark run failed: %s", run_id
            )

            return BenchmarkRun(
                id=run_id,
                model=model,
                quantization=request.quantization,
                prompt=request.prompt,
                repetition=request.repetition,
                is_warmup=request.is_warmup,
                metrics=None,
                status="failed",
                error=str(error),
                timestamp=timestamp,
            )

    # Retrieve actual model storage sizes from Ollama
    async def get_model_sizes(self) -> dict[str, float]:

        async with httpx.AsyncClient(timeout=10) as client:

            response = await client.get(
                f"{settings.OLLAMA_BASE_URL}/api/tags"
            )

            response.raise_for_status()

            models = response.json().get("models", [])

            return {
                model["name"]: model["size"] / 1_000_000
                for model in models
                if "name" in model and "size" in model
            }


# Shared benchmark service instance
benchmark_service = BenchmarkService()