from typing import Literal

from pydantic import BaseModel, Field, field_validator
from pydantic.alias_generators import to_camel
from pydantic import ConfigDict


# Supported model quantization levels
Quantization = Literal["FP16", "INT8", "INT4"]

# Benchmark execution states
BenchmarkStatus = Literal[
    "idle",
    "pending",
    "running",
    "completed",
    "failed",
    "cancelled",
]


# Convert Python snake_case fields to frontend camelCase
class BenchmarkBaseModel(BaseModel):
    model_config = ConfigDict(
        alias_generator=to_camel,
        populate_by_name=True,
    )


# Configuration submitted from the Experiments dashboard
class BenchmarkConfig(BenchmarkBaseModel):

    name: str = Field(min_length=1, max_length=200)

    quantizations: list[Quantization] = Field(
        min_length=1,
        max_length=3,
    )

    prompts: list[str] = Field(
        min_length=1,
        max_length=10,
    )

    repetitions: int = Field(default=3, ge=1, le=10)

    warmup_runs: int = Field(default=1, ge=0, le=5)

    temperature: float = Field(default=0.0, ge=0, le=1)

    max_tokens: int = Field(default=256, ge=1, le=4096)

    # Prevent duplicate quantization selections
    @field_validator("quantizations")
    @classmethod
    def validate_quantizations(cls, values):
        if len(values) != len(set(values)):
            raise ValueError("Duplicate quantizations are not allowed")
        return values

    # Prevent empty benchmark prompts
    @field_validator("prompts")
    @classmethod
    def validate_prompts(cls, values):
        cleaned = [prompt.strip() for prompt in values]

        if any(not prompt for prompt in cleaned):
            raise ValueError("Prompts cannot be empty")

        return cleaned

    @field_validator("name")
    @classmethod
    def validate_name(cls, value):
        value = value.strip()

        if not value:
            raise ValueError("Benchmark name cannot be empty")

        return value


# Request for one inference execution
class BenchmarkRunRequest(BenchmarkBaseModel):

    quantization: Quantization

    prompt: str = Field(min_length=1)

    repetition: int = Field(ge=1)

    is_warmup: bool = False

    temperature: float = Field(default=0.0, ge=0, le=1)

    max_tokens: int = Field(default=256, ge=1, le=4096)


# Metrics collected from an individual inference run
class BenchmarkMetrics(BenchmarkBaseModel):

    latency_ms: float

    ttft_ms: float | None = None

    tpot_ms: float | None = None

    tokens_per_second: float

    prompt_tokens: int

    completion_tokens: int

    model_load_ms: float

    generation_ms: float

    prompt_evaluation_ms: float

    memory_usage_mb: float | None = None


# Result of an individual benchmark run
class BenchmarkRun(BenchmarkBaseModel):

    id: str

    model: str

    quantization: Quantization

    prompt: str

    response: str = ""

    repetition: int

    is_warmup: bool

    metrics: BenchmarkMetrics | None = None

    status: Literal["completed", "failed"]

    error: str | None = None

    timestamp: str


# Aggregated performance metrics for each quantization
class BenchmarkSummary(BenchmarkBaseModel):

    quantization: Quantization

    model: str

    total_runs: int

    successful_runs: int

    failed_runs: int

    average_latency_ms: float | None = None

    median_latency_ms: float | None = None

    min_latency_ms: float | None = None

    max_latency_ms: float | None = None

    p95_latency_ms: float | None = None

    average_ttft_ms: float | None = None

    average_tpot_ms: float | None = None

    average_tokens_per_second: float | None = None

    average_completion_tokens: float | None = None

    average_memory_usage_mb: float | None = None

    model_size_mb: float | None = None

    accuracy_score: float | None = None


# Current execution progress
class BenchmarkProgress(BenchmarkBaseModel):

    benchmark_id: str

    status: BenchmarkStatus = "pending"

    total_runs: int = 0

    completed_runs: int = 0

    current_quantization: Quantization | None = None

    current_prompt: str | None = None

    phase: Literal["warmup", "measurement"] | None = None

    percentage: float = 0.0

    elapsed_ms: float = 0.0


# Complete benchmark experiment
class BenchmarkExperiment(BenchmarkBaseModel):

    id: str

    config: BenchmarkConfig

    status: BenchmarkStatus = "pending"

    runs: list[BenchmarkRun] = Field(default_factory=list)

    summaries: list[BenchmarkSummary] = Field(
        default_factory=list
    )

    progress: BenchmarkProgress

    created_at: str

    completed_at: str | None = None

    duration_ms: float | None = None

    error: str | None = None