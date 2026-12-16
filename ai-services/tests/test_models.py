import pytest
from pydantic import ValidationError

from app.models.benchmark import BenchmarkConfig, BenchmarkRunRequest


def _cfg(**kw):
    base = dict(name="exp", quantizations=["INT4"], prompts=["hi"])
    base.update(kw)
    return BenchmarkConfig(**base)


def test_config_valid_and_cleans():
    c = _cfg(name="  exp  ", prompts=["  a  ", "b"])
    assert c.name == "exp"
    assert c.prompts == ["a", "b"]
    assert c.repetitions == 3


def test_config_camel_case_alias():
    c = BenchmarkConfig.model_validate(
        {"name": "e", "quantizations": ["FP16"], "prompts": ["p"], "warmupRuns": 2, "maxTokens": 10}
    )
    assert c.warmup_runs == 2
    assert c.max_tokens == 10
    assert "warmupRuns" in c.model_dump(by_alias=True)


@pytest.mark.parametrize(
    "kw",
    [
        {"quantizations": ["INT4", "INT4"]},
        {"prompts": ["   "]},
        {"name": "   "},
        {"quantizations": ["INT2"]},
        {"temperature": 1.5},
        {"repetitions": 0},
    ],
)
def test_config_invalid(kw):
    with pytest.raises(ValidationError):
        _cfg(**kw)


def test_run_request_validation():
    r = BenchmarkRunRequest(quantization="INT8", prompt="p", repetition=1)
    assert r.is_warmup is False
    with pytest.raises(ValidationError):
        BenchmarkRunRequest(quantization="INT8", prompt="", repetition=1)
    with pytest.raises(ValidationError):
        BenchmarkRunRequest(quantization="INT8", prompt="p", repetition=0)
