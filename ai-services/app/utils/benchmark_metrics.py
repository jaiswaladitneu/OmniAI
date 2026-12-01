import math
from statistics import mean, median

from app.models.benchmark import (
    BenchmarkRun,
    BenchmarkSummary,
    Quantization,
)
from app.core.config import MODEL_REGISTRY


# Calculate average while ignoring unavailable values
def safe_average(values: list[float | None]) -> float | None:

    valid_values = [
        value for value in values
        if value is not None
    ]

    return mean(valid_values) if valid_values else None


# Calculate percentile using linear interpolation
def calculate_percentile(
    values: list[float],
    percentile: float,
) -> float | None:

    if not values:
        return None

    if not 0 <= percentile <= 100:
        raise ValueError("Percentile must be between 0 and 100")

    sorted_values = sorted(values)

    position = (len(sorted_values) - 1) * percentile / 100

    lower = math.floor(position)
    upper = math.ceil(position)

    if lower == upper:
        return sorted_values[lower]

    weight = position - lower

    return (
        sorted_values[lower] * (1 - weight)
        + sorted_values[upper] * weight
    )


# Aggregate benchmark results for one quantization
def aggregate_metrics(
    runs: list[BenchmarkRun],
    quantization: Quantization,
    model_size_mb: float | None = None,
) -> BenchmarkSummary:

    # Exclude warm-up runs from final statistics
    measured_runs = [
        run for run in runs
        if run.quantization == quantization
        and not run.is_warmup
    ]

    # Only successful runs contribute performance metrics
    successful_runs = [
        run for run in measured_runs
        if run.status == "completed"
        and run.metrics is not None
    ]

    failed_runs = [
        run for run in measured_runs
        if run.status == "failed"
    ]

    metrics = [
        run.metrics for run in successful_runs
        if run.metrics is not None
    ]

    latencies = [
        metric.latency_ms for metric in metrics
    ]

    return BenchmarkSummary(

        quantization=quantization,

        model=MODEL_REGISTRY[quantization],

        total_runs=len(measured_runs),

        successful_runs=len(successful_runs),

        failed_runs=len(failed_runs),

        average_latency_ms=safe_average(latencies),

        median_latency_ms=(
            median(latencies) if latencies else None
        ),

        min_latency_ms=(
            min(latencies) if latencies else None
        ),

        max_latency_ms=(
            max(latencies) if latencies else None
        ),

        p95_latency_ms=calculate_percentile(
            latencies, 95
        ),

        average_ttft_ms=safe_average([
            metric.ttft_ms for metric in metrics
        ]),

        average_tpot_ms=safe_average([
            metric.tpot_ms for metric in metrics
        ]),

        average_tokens_per_second=safe_average([
            metric.tokens_per_second
            for metric in metrics
        ]),

        average_completion_tokens=safe_average([
            metric.completion_tokens
            for metric in metrics
        ]),

        average_memory_usage_mb=safe_average([
            metric.memory_usage_mb
            for metric in metrics
        ]),

        model_size_mb=model_size_mb,

        # Accuracy evaluation will be implemented later
        accuracy_score=None,
    )


# Generate comparison summaries for selected models
def generate_summaries(
    runs: list[BenchmarkRun],
    quantizations: list[Quantization],
    model_sizes: dict[str, float] | None = None,
) -> list[BenchmarkSummary]:

    model_sizes = model_sizes or {}

    return [
        aggregate_metrics(
            runs=runs,
            quantization=quantization,
            model_size_mb=model_sizes.get(
                MODEL_REGISTRY[quantization]
            ),
        )
        for quantization in quantizations
    ]