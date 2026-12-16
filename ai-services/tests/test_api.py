import json

import httpx
import pytest

from app.services.ollama_service import ollama_service
from tests.conftest import ollama_final_chunk

REQ = httpx.Request("POST", "http://ollama/api/chat")


def status_error(code=500):
    return httpx.HTTPStatusError(
        "boom", request=REQ, response=httpx.Response(code, request=REQ)
    )


def chat_body(**kw):
    body = {"messages": [{"role": "user", "content": "hello"}]}
    body.update(kw)
    return body


def raising(exc):
    async def _raise(*a, **k):
        raise exc
    return _raise


def stream_of(chunks, exc=None):
    async def _stream(*a, **k):
        for c in chunks:
            yield c
        if exc is not None:
            raise exc
    return _stream


def ndjson(resp):
    return [json.loads(line) for line in resp.text.splitlines() if line.strip()]


# ---------- root / health ----------

def test_root(client):
    r = client.get("/")
    assert r.status_code == 200
    assert r.json()["status"] == "running"


def test_health_healthy(client, monkeypatch):
    async def ok():
        return {"models": [{"name": "a"}, {"name": "b"}]}
    monkeypatch.setattr(ollama_service, "health_check", ok)
    r = client.get("/health")
    assert r.status_code == 200
    assert r.json() == {"status": "healthy", "ollama": "connected", "available_models": 2}


def test_health_degraded(client, monkeypatch):
    monkeypatch.setattr(ollama_service, "health_check", raising(httpx.ConnectError("down")))
    r = client.get("/health")
    assert r.status_code == 503
    assert r.json() == {"status": "degraded", "ollama": "disconnected"}


# ---------- /chat ----------

def test_chat_success(client, monkeypatch):
    captured = {}

    async def fake_chat(**kw):
        captured.update(kw)
        return {
            "message": {"role": "assistant", "content": "hi there"},
            "prompt_eval_count": 3,
            "eval_count": 6,
            "eval_duration": 3_000_000_000,
        }
    monkeypatch.setattr(ollama_service, "chat", fake_chat)
    r = client.post("/api/v1/chat", json=chat_body(quantization="FP16", temperature=0.5, max_tokens=64))
    assert r.status_code == 200
    data = r.json()
    assert data["message"] == {"role": "assistant", "content": "hi there"}
    assert data["model"] == "qwen2.5:1.5b-instruct-fp16"
    assert data["quantization"] == "FP16"
    assert data["metrics"]["tokens_per_second"] == 2.0
    assert data["metrics"]["total_tokens"] == 9
    assert captured["temperature"] == 0.5
    assert captured["max_tokens"] == 64
    assert captured["messages"] == [{"role": "user", "content": "hello"}]


@pytest.mark.parametrize(
    "exc,code,detail",
    [
        (httpx.ReadTimeout("slow"), 504, "Model inference timed out."),
        (httpx.ConnectError("down"), 503, "Unable to connect to Ollama."),
        (status_error(404), 502, "Ollama returned an error: 404"),
    ],
)
def test_chat_errors(client, monkeypatch, exc, code, detail):
    monkeypatch.setattr(ollama_service, "chat", raising(exc))
    r = client.post("/api/v1/chat", json=chat_body())
    assert r.status_code == code
    assert r.json()["detail"] == detail


@pytest.mark.parametrize(
    "body",
    [
        chat_body(quantization="INT2"),
        chat_body(temperature=1.5),
        chat_body(temperature=-0.1),
        chat_body(max_tokens=0),
        chat_body(max_tokens=5000),
        {"messages": []},
        {"messages": [{"role": "robot", "content": "x"}]},
        {},
    ],
)
def test_chat_validation_422(client, body):
    assert client.post("/api/v1/chat", json=body).status_code == 422
    assert client.post("/api/v1/chat/stream", json=body).status_code == 422


# ---------- /chat/stream ----------

def test_stream_tokens_and_done(client, monkeypatch):
    chunks = [
        {"message": {"content": "Hel"}, "done": False},
        {"message": {"content": ""}, "done": False},
        {"message": {"content": "lo"}, "done": False},
        ollama_final_chunk(eval_count=3),
    ]
    monkeypatch.setattr(ollama_service, "stream_chat", stream_of(chunks))
    r = client.post("/api/v1/chat/stream", json=chat_body())
    assert r.status_code == 200
    assert r.headers["content-type"].startswith("application/x-ndjson")
    assert r.headers["cache-control"] == "no-cache"
    assert r.headers["x-accel-buffering"] == "no"
    events = ndjson(r)
    assert [e["type"] for e in events] == ["token", "token", "done"]
    assert events[0]["content"] == "Hel"
    assert events[0]["ttft_ms"] is not None
    assert events[0]["ttft_ms"] == events[1]["ttft_ms"]
    done = events[-1]
    assert done["message"]["content"] == "Hello"
    assert done["model"] == "qwen2.5:1.5b"
    assert done["metrics"]["tokens_per_second"] == 1.5
    assert done["metrics"]["ttft_ms"] == events[0]["ttft_ms"]
    assert done["metrics"]["tpot_ms"] is not None and done["metrics"]["tpot_ms"] >= 0
    assert len({e["id"] for e in events}) == 1


def test_stream_done_without_content_has_null_ttft_tpot(client, monkeypatch):
    monkeypatch.setattr(
        ollama_service, "stream_chat", stream_of([ollama_final_chunk(eval_count=1)])
    )
    events = ndjson(client.post("/api/v1/chat/stream", json=chat_body()))
    assert [e["type"] for e in events] == ["done"]
    assert events[0]["metrics"]["ttft_ms"] is None
    assert events[0]["metrics"]["tpot_ms"] is None


def test_stream_content_in_final_chunk(client, monkeypatch):
    monkeypatch.setattr(
        ollama_service,
        "stream_chat",
        stream_of([ollama_final_chunk(message={"content": "all"}, eval_count=1)]),
    )
    events = ndjson(client.post("/api/v1/chat/stream", json=chat_body()))
    assert [e["type"] for e in events] == ["token", "done"]
    assert events[1]["message"]["content"] == "all"


@pytest.mark.parametrize(
    "exc,message",
    [
        (httpx.ReadTimeout("slow"), "Model inference timed out."),
        (httpx.ConnectError("down"), "Unable to connect to Ollama."),
        (status_error(500), "Ollama returned an error: 500"),
        (RuntimeError("model crashed"), "Streaming inference failed."),
    ],
)
def test_stream_error_events(client, monkeypatch, exc, message):
    monkeypatch.setattr(
        ollama_service, "stream_chat", stream_of([{"message": {"content": "a"}}], exc)
    )
    events = ndjson(client.post("/api/v1/chat/stream", json=chat_body()))
    assert events[0]["type"] == "token"
    assert events[-1] == {"type": "error", "message": message}


def test_stream_incomplete_reports_error(client, monkeypatch):
    monkeypatch.setattr(
        ollama_service, "stream_chat", stream_of([{"message": {"content": "a"}, "done": False}])
    )
    events = ndjson(client.post("/api/v1/chat/stream", json=chat_body()))
    assert events[-1] == {"type": "error", "message": "Streaming inference failed."}


# ---------- /models ----------

def test_models(client):
    r = client.get("/api/v1/models")
    assert r.status_code == 200
    models = r.json()["models"]
    assert {m["quantization"] for m in models} == {"FP16", "INT8", "INT4"}
    assert {"quantization": "INT4", "model": "qwen2.5:1.5b"} in models


# ---------- /benchmarks/run ----------

RUN_BODY = {"quantization": "INT8", "prompt": "What is 2+2?", "repetition": 2, "isWarmup": True}


def test_benchmark_run_success(client, monkeypatch):
    chunks = [
        {"message": {"content": "4"}},
        {"message": {"content": "!"}},
        ollama_final_chunk(eval_count=2),
    ]
    monkeypatch.setattr(ollama_service, "stream_chat", stream_of(chunks))
    r = client.post("/api/v1/benchmarks/run", json=RUN_BODY)
    assert r.status_code == 200
    data = r.json()
    assert data["status"] == "completed"
    assert data["response"] == "4!"
    assert data["model"] == "qwen2.5:1.5b-instruct-q8_0"
    assert data["repetition"] == 2
    assert data["isWarmup"] is True
    m = data["metrics"]
    assert m["tokensPerSecond"] == 1.0
    assert m["completionTokens"] == 2
    assert m["ttftMs"] is not None
    assert m["tpotMs"] is not None
    assert m["memoryUsageMb"] is None
    assert data["error"] is None


def test_benchmark_run_failure(client, monkeypatch):
    monkeypatch.setattr(ollama_service, "stream_chat", stream_of([], httpx.ConnectError("down")))
    r = client.post("/api/v1/benchmarks/run", json=RUN_BODY)
    assert r.status_code == 200
    data = r.json()
    assert data["status"] == "failed"
    assert data["metrics"] is None
    assert data["response"] == ""
    assert "down" in data["error"]


def test_benchmark_run_incomplete_stream_fails(client, monkeypatch):
    monkeypatch.setattr(ollama_service, "stream_chat", stream_of([{"message": {"content": "x"}}]))
    data = client.post("/api/v1/benchmarks/run", json=RUN_BODY).json()
    assert data["status"] == "failed"
    assert "ended before completion" in data["error"]


@pytest.mark.parametrize(
    "body",
    [
        {**RUN_BODY, "quantization": "FP32"},
        {**RUN_BODY, "temperature": 2},
        {**RUN_BODY, "prompt": ""},
        {**RUN_BODY, "repetition": 0},
    ],
)
def test_benchmark_run_validation(client, body):
    assert client.post("/api/v1/benchmarks/run", json=body).status_code == 422


# ---------- /benchmarks/model-sizes ----------

def test_model_sizes_success(client, mock_ollama):
    seen = mock_ollama(
        lambda req: httpx.Response(
            200,
            json={"models": [
                {"name": "qwen2.5:1.5b", "size": 986_000_000},
                {"name": "no-size"},
                {"size": 1},
            ]},
        )
    )
    r = client.get("/api/v1/benchmarks/model-sizes")
    assert r.status_code == 200
    assert r.json() == {"unit": "MB", "modelSizes": {"qwen2.5:1.5b": 986.0}}
    assert seen[0].url.path == "/api/tags"


def test_model_sizes_timeout(client, mock_ollama):
    def handler(req):
        raise httpx.ReadTimeout("slow", request=req)
    mock_ollama(handler)
    r = client.get("/api/v1/benchmarks/model-sizes")
    assert r.status_code == 504
    assert r.json()["detail"] == "Ollama request timed out"


@pytest.mark.parametrize("mode", ["status", "connect"])
def test_model_sizes_http_error(client, mock_ollama, mode):
    def handler(req):
        if mode == "connect":
            raise httpx.ConnectError("down", request=req)
        return httpx.Response(500)
    mock_ollama(handler)
    r = client.get("/api/v1/benchmarks/model-sizes")
    assert r.status_code == 502
    assert r.json()["detail"] == "Unable to retrieve model sizes from Ollama"


def test_chat_other_failures_return_502(client, monkeypatch):
    monkeypatch.setattr(ollama_service, "chat", raising(httpx.ReadError("dropped")))
    payload = {"messages": [{"role": "user", "content": "hi"}]}
    response = client.post("/api/v1/chat", json=payload)
    assert response.status_code == 502
    assert response.json()["detail"] == "Inference failed."

    monkeypatch.setattr(ollama_service, "chat", raising(ValueError("bad json")))
    assert client.post("/api/v1/chat", json=payload).status_code == 502


def test_health_degraded_on_invalid_json(client, monkeypatch):
    monkeypatch.setattr(ollama_service, "health_check", raising(ValueError("not json")))
    response = client.get("/health")
    assert response.status_code == 503
    assert response.json()["status"] == "degraded"
