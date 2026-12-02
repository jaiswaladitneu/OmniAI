package com.omniai.models;

import java.util.List;

public final class BenchmarkModels {

    private BenchmarkModels() {
    }

    // Supported model quantization levels
    public enum Quantization {
        FP16,
        INT8,
        INT4
    }

    // Configuration submitted from the frontend
    public record BenchmarkConfig(
        String name,
        List<Quantization> quantizations,
        List<String> prompts,
        int repetitions,
        int warmupRuns,
        double temperature,
        int maxTokens
    ) {

        // Calculate total measured inference runs
        public int measuredRuns() {
            return quantizations.size()
                * prompts.size()
                * repetitions;
        }

        // Calculate total warm-up runs
        public int totalWarmupRuns() {
            return quantizations.size() * warmupRuns;
        }

        // Calculate complete benchmark workload
        public int totalRuns() {
            return measuredRuns() + totalWarmupRuns();
        }
    }

    // Request sent to the Python benchmark API
    public record BenchmarkRunRequest(
        Quantization quantization,
        String prompt,
        int repetition,
        boolean isWarmup,
        double temperature,
        int maxTokens
    ) {
    }

    // Performance metrics for individual inference
    public record BenchmarkMetrics(
        double latencyMs,
        Double ttftMs,
        Double tpotMs,
        double tokensPerSecond,
        int promptTokens,
        int completionTokens,
        double modelLoadMs,
        double generationMs,
        double promptEvaluationMs,
        Double memoryUsageMb
    ) {
    }

    // Result returned by Python benchmark service
    public record BenchmarkRun(
        String id,
        String model,
        Quantization quantization,
        String prompt,
        String response,
        int repetition,
        boolean isWarmup,
        BenchmarkMetrics metrics,
        String status,
        String error,
        String timestamp
    ) {
    }

    // Aggregated metrics for each quantization level
    public record BenchmarkSummary(
        Quantization quantization,
        String model,
        int totalRuns,
        int successfulRuns,
        int failedRuns,
        Double averageLatencyMs,
        Double medianLatencyMs,
        Double minLatencyMs,
        Double maxLatencyMs,
        Double p95LatencyMs,
        Double averageTtftMs,
        Double averageTpotMs,
        Double averageTokensPerSecond,
        Double averageCompletionTokens,
        Double averageMemoryUsageMb,
        Double modelSizeMb,
        Double accuracyScore
    ) {
    }

    // Current benchmark execution progress
    public record BenchmarkProgress(
        String benchmarkId,
        String status,
        int totalRuns,
        int completedRuns,
        Quantization currentQuantization,
        String currentPrompt,
        String phase,
        double percentage,
        long elapsedMs
    ) {
    }

    // Complete benchmark experiment
    public record BenchmarkExperiment(
        String id,
        BenchmarkConfig config,
        String status,
        List<BenchmarkRun> runs,
        List<BenchmarkSummary> summaries,
        BenchmarkProgress progress,
        String createdAt,
        String completedAt,
        Long durationMs,
        String error
    ) {
    }
}