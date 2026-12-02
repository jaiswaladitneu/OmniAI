package com.omniai.utils;

import com.omniai.models.BenchmarkModels.*;

import java.util.*;
import java.util.function.Function;

public final class BenchmarkMetricsAggregator {

    private BenchmarkMetricsAggregator() {
    }

    // Generate summaries for all selected quantizations
    public static List<BenchmarkSummary> generateSummaries(
        List<BenchmarkRun> runs,
        List<Quantization> quantizations,
        Map<String, Double> modelSizes
    ) {

        return quantizations.stream()
            .map(quantization ->
                aggregate(runs, quantization, modelSizes)
            )
            .toList();
    }

    // Aggregate results for one quantization
    private static BenchmarkSummary aggregate(
        List<BenchmarkRun> runs,
        Quantization quantization,
        Map<String, Double> modelSizes
    ) {

        // Exclude warm-up runs
        List<BenchmarkRun> measuredRuns = runs.stream()
            .filter(run ->
                run.quantization() == quantization
                && !run.isWarmup()
            )
            .toList();

        // Include only successful inference runs
        List<BenchmarkMetrics> metrics = measuredRuns.stream()
            .filter(run ->
                "completed".equals(run.status())
                && run.metrics() != null
            )
            .map(BenchmarkRun::metrics)
            .toList();

        List<Double> latencies = metrics.stream()
            .map(BenchmarkMetrics::latencyMs)
            .sorted()
            .toList();

        int successfulRuns = metrics.size();

        int failedRuns =
            measuredRuns.size() - successfulRuns;

        String model = modelName(quantization);

        return new BenchmarkSummary(

            quantization,

            model,

            measuredRuns.size(),

            successfulRuns,

            failedRuns,

            average(metrics, BenchmarkMetrics::latencyMs),

            percentile(latencies, 50),

            latencies.isEmpty()
                ? null
                : latencies.getFirst(),

            latencies.isEmpty()
                ? null
                : latencies.getLast(),

            percentile(latencies, 95),

            average(metrics, BenchmarkMetrics::ttftMs),

            average(metrics, BenchmarkMetrics::tpotMs),

            average(
                metrics,
                BenchmarkMetrics::tokensPerSecond
            ),

            average(
                metrics,
                metric -> (double) metric.completionTokens()
            ),

            average(
                metrics,
                BenchmarkMetrics::memoryUsageMb
            ),

            modelSizes.get(model),

            // Accuracy evaluation is not implemented yet
            null
        );
    }

    // Calculate average while ignoring unavailable values
    private static Double average(
        List<BenchmarkMetrics> metrics,
        Function<BenchmarkMetrics, Double> extractor
    ) {

        var result = metrics.stream()
            .map(extractor)
            .filter(Objects::nonNull)
            .mapToDouble(Double::doubleValue)
            .average();

        return result.isPresent()
            ? result.getAsDouble()
            : null;
    }

    // Calculate percentile using linear interpolation
    private static Double percentile(
        List<Double> sortedValues,
        double percentile
    ) {

        if (sortedValues.isEmpty()) {
            return null;
        }

        double position =
            (sortedValues.size() - 1)
            * percentile / 100.0;

        int lower = (int) Math.floor(position);

        int upper = (int) Math.ceil(position);

        if (lower == upper) {
            return sortedValues.get(lower);
        }

        double weight = position - lower;

        return sortedValues.get(lower) * (1 - weight)
            + sortedValues.get(upper) * weight;
    }

    // Resolve the Ollama model name
    private static String modelName(
        Quantization quantization
    ) {

        return switch (quantization) {

            case FP16 ->
                "qwen2.5:1.5b-instruct-fp16";

            case INT8 ->
                "qwen2.5:1.5b-instruct-q8_0";

            case INT4 ->
                "qwen2.5:1.5b";
        };
    }
}