import pytest

from app.utils.metrics import calculate_metrics, ns_to_ms
from app.utils.benchmark_metrics import (
    aggregate_metrics,
    calculate_percentile,
    generate_summaries,
    safe_average,
)
from app.models.benchmark import BenchmarkMetrics, BenchmarkRun


def test_ns_to_ms_rounds():
    assert ns_to_ms(1_234_567) == 1.23
    assert ns_to_ms(0) == 0


def test_calculate_metrics_full_response():
    m = calculate_metrics(
        {
            "prompt_eval_count": 10,
            "eval_count": 50,
            "eval_duration": 2_000_000_000,
            "load_duration": 5_000_000,
            "prompt_eval_duration": 1_000_000,
        },
        123.456,
    )
    assert m.latency_ms == 123.46
    assert m.tokens_per_second == 25.0
    assert m.total_tokens == 60
    assert m.model_load_ms == 5.0
    assert m.generation_ms == 2000.0
    assert m.prompt_evaluation_ms == 1.0
    assert m.ttft_ms is None


def test_calculate_metrics_zero_duration_and_empty():
    m = calculate_metrics({"eval_count": 10, "eval_duration": 0}, 0)
    assert m.tokens_per_second == 0
    empty = calculate_metrics({}, 1.0)
    assert empty.prompt_tokens == 0
    assert empty.completion_tokens == 0
    assert empty.total_tokens == 0
    assert empty.tokens_per_second == 0


def test_safe_average():
    assert safe_average([]) is None
    assert safe_average([None, None]) is None
    assert safe_average([1, None, 3]) == 2


def test_calculate_percentile():
    assert calculate_percentile([], 95) is None
    assert calculate_percentile([5], 95) == 5
    assert calculate_percentile([1, 2, 3, 4, 5], 50) == 3
    assert calculate_percentile([10, 20], 50) == 15
    assert calculate_percentile([4, 1, 3, 2], 0) == 1
    assert calculate_percentile([4, 1, 3, 2], 100) == 4
    with pytest.raises(ValueError):
        calculate_percentile([1], 101)
    with pytest.raises(ValueError):
        calculate_percentile([1], -1)


def _run(q="INT4", status="completed", warmup=False, latency=100.0, ttft=10.0, tpot=None):
    metrics = (
        BenchmarkMetrics(
            latency_ms=latency,
            ttft_ms=ttft,
            tpot_ms=tpot,
            tokens_per_second=20.0,
            prompt_tokens=5,
            completion_tokens=10,
            model_load_ms=1.0,
            generation_ms=50.0,
            prompt_evaluation_ms=2.0,
        )
        if status == "completed"
        else None
    )
    return BenchmarkRun(
        id="x",
        model="m",
        quantization=q,
        prompt="p",
        repetition=1,
        is_warmup=warmup,
        metrics=metrics,
        status=status,
        timestamp="t",
    )


def test_aggregate_metrics_excludes_warmup_and_counts_failures():
    runs = [
        _run(latency=100, tpot=5.0),
        _run(latency=300, tpot=None),
        _run(latency=9999, warmup=True),
        _run(status="failed"),
        _run(q="FP16", latency=1),
    ]
    s = aggregate_metrics(runs, "INT4", model_size_mb=986.0)
    assert s.model == "qwen2.5:1.5b"
    assert s.total_runs == 3
    assert s.successful_runs == 2
    assert s.failed_runs == 1
    assert s.average_latency_ms == 200
    assert s.median_latency_ms == 200
    assert s.min_latency_ms == 100
    assert s.max_latency_ms == 300
    assert s.p95_latency_ms == pytest.approx(290)
    assert s.average_tpot_ms == 5.0
    assert s.average_memory_usage_mb is None
    assert s.model_size_mb == 986.0
    assert s.accuracy_score is None


def test_aggregate_metrics_no_runs():
    s = aggregate_metrics([], "INT8")
    assert s.total_runs == 0
    assert s.average_latency_ms is None
    assert s.median_latency_ms is None
    assert s.min_latency_ms is None
    assert s.max_latency_ms is None
    assert s.p95_latency_ms is None


def test_generate_summaries_with_and_without_sizes():
    runs = [_run(q="INT4"), _run(q="FP16")]
    out = generate_summaries(
        runs, ["INT4", "FP16"], {"qwen2.5:1.5b": 986.0}
    )
    assert [s.quantization for s in out] == ["INT4", "FP16"]
    assert out[0].model_size_mb == 986.0
    assert out[1].model_size_mb is None
    assert generate_summaries(runs, ["INT8"])[0].total_runs == 0
