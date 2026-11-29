from app.models.chat import InferenceMetrics


def ns_to_ms(value: int) -> float:
    return round(value / 1_000_000, 2)


def calculate_metrics(
    response: dict,
    latency_ms: float
) -> InferenceMetrics:

    prompt_tokens = response.get(
        "prompt_eval_count", 0
    )

    completion_tokens = response.get(
        "eval_count", 0
    )

    generation_duration = response.get(
        "eval_duration", 0
    )

    tokens_per_second = (
        completion_tokens /
        (generation_duration / 1_000_000_000)
        if generation_duration > 0
        else 0
    )

    return InferenceMetrics(
        latency_ms=round(latency_ms, 2),

        ttft_ms=None,

        tokens_per_second=round(
            tokens_per_second, 2
        ),

        prompt_tokens=prompt_tokens,

        completion_tokens=completion_tokens,

        total_tokens=(
            prompt_tokens + completion_tokens
        ),

        model_load_ms=ns_to_ms(
            response.get("load_duration", 0)
        ),

        generation_ms=ns_to_ms(
            generation_duration
        ),

        prompt_evaluation_ms=ns_to_ms(
            response.get("prompt_eval_duration", 0)
        )
    )