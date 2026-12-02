import axios from "axios";

import type {
  BenchmarkConfig,
  BenchmarkExperiment,
} from "../types/benchmark";

// Akka backend base URL
const BASE_URL =
  import.meta.env.VITE_API_BASE_URL ||
  "http://127.0.0.1:8080";

// Benchmark API endpoint
const BENCHMARK_URL = `${BASE_URL}/api/v1/benchmarks`;

// Response returned by cancel and delete operations
interface BenchmarkReply {
  success: boolean;
  experiment: BenchmarkExperiment | null;
  error: string | null;
}

// Configure HTTP client
const api = axios.create({
  timeout: 15000,
  headers: {
    "Content-Type": "application/json",
  },
});

// Extract meaningful backend error messages
function handleError(error: unknown): never {
  if (axios.isAxiosError(error)) {
    const message =
      error.response?.data?.error ||
      error.response?.data?.message ||
      error.message;

    throw new Error(message);
  }

  if (error instanceof Error) {
    throw error;
  }

  throw new Error("An unexpected benchmark error occurred.");
}

// Start a new benchmark experiment
export async function startBenchmark(
  config: BenchmarkConfig
): Promise<BenchmarkExperiment> {
  try {
    const response = await api.post<BenchmarkExperiment>(
      BENCHMARK_URL,
      config
    );

    return response.data;
  } catch (error) {
    return handleError(error);
  }
}

// Retrieve all benchmark experiments
export async function listBenchmarks(): Promise<
  BenchmarkExperiment[]
> {
  try {
    const response = await api.get<BenchmarkExperiment[]>(
      BENCHMARK_URL
    );

    return response.data;
  } catch (error) {
    return handleError(error);
  }
}

// Retrieve a specific benchmark experiment
export async function getBenchmark(
  benchmarkId: string
): Promise<BenchmarkExperiment> {
  try {
    const response = await api.get<BenchmarkExperiment>(
      `${BENCHMARK_URL}/${encodeURIComponent(benchmarkId)}`
    );

    return response.data;
  } catch (error) {
    return handleError(error);
  }
}

// Request cancellation of an active benchmark
export async function cancelBenchmark(
  benchmarkId: string
): Promise<BenchmarkReply> {
  try {
    const response = await api.post<BenchmarkReply>(
      `${BENCHMARK_URL}/${encodeURIComponent(benchmarkId)}/cancel`
    );

    return response.data;
  } catch (error) {
    return handleError(error);
  }
}

// Delete a benchmark experiment
export async function deleteBenchmark(
  benchmarkId: string
): Promise<BenchmarkReply> {
  try {
    const response = await api.delete<BenchmarkReply>(
      `${BENCHMARK_URL}/${encodeURIComponent(benchmarkId)}`
    );

    return response.data;
  } catch (error) {
    return handleError(error);
  }
}