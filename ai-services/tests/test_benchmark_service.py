import asyncio

from app.models.benchmark import BenchmarkRunRequest
from app.services import benchmark_service as bs_module
from app.services.benchmark_service import BenchmarkService


def _req():
    return BenchmarkRunRequest(quantization="INT4", prompt="p", repetition=1)


def _fake_stream(events):
    async def gen(_request):
        for e in events:
            yield e
    return gen


def test_execute_run_error_event(monkeypatch):
    monkeypatch.setattr(
        bs_module.inference_service,
        "generate_streaming_response",
        _fake_stream([{"type": "error", "message": "bad"}]),
    )
    run = asyncio.run(BenchmarkService().execute_run(_req()))
    assert run.status == "failed"
    assert run.error == "bad"


def test_execute_run_error_event_default_message(monkeypatch):
    monkeypatch.setattr(
        bs_module.inference_service,
        "generate_streaming_response",
        _fake_stream([{"type": "error"}]),
    )
    run = asyncio.run(BenchmarkService().execute_run(_req()))
    assert run.error == "Inference failed"


def test_execute_run_no_done_event(monkeypatch):
    monkeypatch.setattr(
        bs_module.inference_service,
        "generate_streaming_response",
        _fake_stream([{"type": "token", "content": "x"}]),
    )
    run = asyncio.run(BenchmarkService().execute_run(_req()))
    assert run.status == "failed"
    assert run.error == "Inference ended without a final response"
