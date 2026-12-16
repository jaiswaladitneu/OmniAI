import asyncio
import json

import httpx
import pytest

from app.services.ollama_service import OllamaService


async def collect(agen):
    return [item async for item in agen]


def test_health_check_success(mock_ollama):
    seen = mock_ollama(lambda r: httpx.Response(200, json={"models": [1]}))
    assert asyncio.run(OllamaService().health_check()) == {"models": [1]}
    assert seen[0].method == "GET"
    assert seen[0].url.path == "/api/tags"


def test_health_check_raises_on_status(mock_ollama):
    mock_ollama(lambda r: httpx.Response(500))
    with pytest.raises(httpx.HTTPStatusError):
        asyncio.run(OllamaService().health_check())


def test_chat_sends_payload(mock_ollama):
    seen = mock_ollama(lambda r: httpx.Response(200, json={"message": {"content": "ok"}}))
    result = asyncio.run(
        OllamaService().chat(model="m", messages=[{"role": "user", "content": "x"}], temperature=0.2, max_tokens=7)
    )
    assert result["message"]["content"] == "ok"
    body = json.loads(seen[0].content)
    assert seen[0].url.path == "/api/chat"
    assert body["stream"] is False
    assert body["options"] == {"temperature": 0.2, "num_predict": 7, "num_ctx": 4096}


def test_chat_raises_on_status(mock_ollama):
    mock_ollama(lambda r: httpx.Response(503))
    with pytest.raises(httpx.HTTPStatusError):
        asyncio.run(OllamaService().chat(model="m", messages=[], temperature=0, max_tokens=1))


def test_stream_chat_parses_ndjson_and_skips_blank(mock_ollama):
    lines = '{"message":{"content":"a"}}\n\n   \n{"done":true}\n'
    seen = mock_ollama(lambda r: httpx.Response(200, content=lines.encode()))
    chunks = asyncio.run(collect(OllamaService().stream_chat(model="m", messages=[], temperature=0, max_tokens=1)))
    assert chunks == [{"message": {"content": "a"}}, {"done": True}]
    assert json.loads(seen[0].content)["stream"] is True


def test_stream_chat_error_chunk(mock_ollama):
    mock_ollama(lambda r: httpx.Response(200, content=b'{"error":"model not found"}\n'))
    with pytest.raises(RuntimeError, match="model not found"):
        asyncio.run(collect(OllamaService().stream_chat(model="m", messages=[], temperature=0, max_tokens=1)))


def test_stream_chat_http_error(mock_ollama):
    mock_ollama(lambda r: httpx.Response(404))
    with pytest.raises(httpx.HTTPStatusError):
        asyncio.run(collect(OllamaService().stream_chat(model="m", messages=[], temperature=0, max_tokens=1)))
