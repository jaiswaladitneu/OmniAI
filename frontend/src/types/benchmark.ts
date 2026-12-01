// Import existing quantization levels
import type { Quantization } from "./playground";

// Define possible benchmark execution states
export type BenchmarkStatus =
  | "idle"
  | "pending"
  | "running"
  | "completed"
  | "failed"
  | "cancelled";

// Define benchmark configuration
export interface BenchmarkConfig {

  // Experiment name
  name: string;

  // Selected quantization levels
  quantizations: Quantization[];

  // Prompts used for benchmarking
  prompts: string[];

  // Number of measured runs per prompt
  repetitions: number;

  // Number of warm-up runs per model
  warmupRuns: number;

  // Model temperature
  temperature: number;

  // Maximum generated tokens
  maxTokens: number;
}

// Define metrics for an individual inference run
export interface BenchmarkMetrics {

  // Total inference latency in milliseconds
  latencyMs: number;

  // Time to First Token
  ttftMs: number | null;

  // Estimated Time Per Output Token
  tpotMs: number | null;

  // Generation throughput
  tokensPerSecond: number;

  // Number of input tokens
  promptTokens: number;

  // Number of generated tokens
  completionTokens: number;

  // Model loading duration
  modelLoadMs: number;

  // Token generation duration
  generationMs: number;

  // Prompt evaluation duration
  promptEvaluationMs: number;

  // Runtime memory consumption
  memoryUsageMb: number | null;
}

// Define the result of an individual benchmark run
export interface BenchmarkRun {

  // Unique run identifier
  id: string;

  // Selected model name
  model: string;

  // Selected quantization level
  quantization: Quantization;

  // Input prompt
  prompt: string;

  // Generated model response
  response: string;

  // Current repetition number
  repetition: number;

  // Identify warm-up runs
  isWarmup: boolean;

  // Inference performance metrics
  metrics: BenchmarkMetrics | null;

  // Execution status
  status: "completed" | "failed";

  // Error message if inference fails
  error: string | null;

  // Execution timestamp
  timestamp: string;
}

// Define aggregated results for each quantization level
export interface BenchmarkSummary {

  // Model quantization level
  quantization: Quantization;

  // Actual model name
  model: string;

  // Number of measured runs
  totalRuns: number;

  // Number of successful measured runs
  successfulRuns: number;

  // Number of failed measured runs
  failedRuns: number;

  // Average total latency
  averageLatencyMs: number | null;

  // Median latency
  medianLatencyMs: number | null;

  // Minimum latency
  minLatencyMs: number | null;

  // Maximum latency
  maxLatencyMs: number | null;

  // 95th percentile latency
  p95LatencyMs: number | null;

  // Average Time to First Token
  averageTtftMs: number | null;

  // Average Time Per Output Token
  averageTpotMs: number | null;

  // Average generation throughput
  averageTokensPerSecond: number | null;

  // Average number of generated tokens
  averageCompletionTokens: number | null;

  // Average runtime memory consumption
  averageMemoryUsageMb: number | null;

  // Model storage size
  modelSizeMb: number | null;

  // Accuracy score when evaluation is available
  accuracyScore: number | null;
}

// Define real-time benchmark progress
export interface BenchmarkProgress {

  // Experiment identifier
  benchmarkId: string;

  // Current execution status
  status: BenchmarkStatus;

  // Total planned inference runs, including warm-ups
  totalRuns: number;

  // Number of finished runs, including failures
  completedRuns: number;

  // Currently executing quantization level
  currentQuantization: Quantization | null;

  // Currently executing prompt
  currentPrompt: string | null;

  // Current execution phase
  phase: "warmup" | "measurement" | null;

  // Progress percentage
  percentage: number;

  // Time elapsed since benchmark started
  elapsedMs: number;
}

// Define a complete benchmark experiment
export interface BenchmarkExperiment {

  // Unique experiment identifier
  id: string;

  // Experiment configuration
  config: BenchmarkConfig;

  // Current experiment status
  status: BenchmarkStatus;

  // Individual inference results
  runs: BenchmarkRun[];

  // Aggregated model comparison results
  summaries: BenchmarkSummary[];

  // Current execution progress
  progress: BenchmarkProgress;

  // Experiment creation timestamp
  createdAt: string;

  // Experiment completion timestamp
  completedAt: string | null;

  // Total benchmark execution duration
  durationMs: number | null;

  // Experiment error message
  error: string | null;
}