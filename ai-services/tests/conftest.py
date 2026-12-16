import httpx
import pytest
from fastapi.testclient import TestClient

from app.main import app


@pytest.fixture
def client():
    with TestClient(app) as test_client:
        yield test_client


@pytest.fixture
def mock_ollama(monkeypatch):
    """Route every httpx.AsyncClient created by app code through a MockTransport.

    Usage: mock_ollama(handler) where handler(request) -> httpx.Response.
    Returns a list that records requests seen by the transport.
    """
    original = httpx.AsyncClient
    seen = []

    def install(handler):
        def recording_handler(request):
            seen.append(request)
            return handler(request)

        def factory(*args, **kwargs):
            kwargs["transport"] = httpx.MockTransport(recording_handler)
            return original(*args, **kwargs)

        monkeypatch.setattr(httpx, "AsyncClient", factory)
        return seen

    return install


def ollama_final_chunk(**overrides):
    chunk = {
        "message": {"role": "assistant", "content": ""},
        "done": True,
        "prompt_eval_count": 5,
        "eval_count": 4,
        "eval_duration": 2_000_000_000,
        "load_duration": 3_000_000,
        "prompt_eval_duration": 1_500_000,
    }
    chunk.update(overrides)
    return chunk
