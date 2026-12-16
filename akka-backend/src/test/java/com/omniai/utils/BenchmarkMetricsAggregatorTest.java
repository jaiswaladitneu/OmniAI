package com.omniai.utils;

import com.omniai.models.BenchmarkModels.*;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class BenchmarkMetricsAggregatorTest {

    private static BenchmarkRun run(Quantization q, double latency, boolean warmup, boolean ok) {
        BenchmarkMetrics metrics = ok
            ? new BenchmarkMetrics(latency, 50.0, 20.0, 40.0, 10, 30, 1.0, latency - 60, 9.0, null)
            : null;
        return new BenchmarkRun("id", "qwen2.5:1.5b", q, "p", ok ? "r" : "", 1, warmup,
            metrics, ok ? "completed" : "failed", ok ? null : "boom", "t");
    }

    @Test
    void summarisesMeasuredRunsPerQuantization() {
        List<BenchmarkRun> runs = List.of(
            run(Quantization.INT4, 100, true, true),    // warm-up: excluded
            run(Quantization.INT4, 200, false, true),
            run(Quantization.INT4, 400, false, true),
            run(Quantization.INT4, 0, false, false),    // failed
            run(Quantization.INT8, 300, false, true)
        );

        var summaries = BenchmarkMetricsAggregator.generateSummaries(
            runs, List.of(Quantization.INT4, Quantization.INT8),
            Map.of("qwen2.5:1.5b", 986.0));

        assertEquals(2, summaries.size());
        var int4 = summaries.get(0);
        assertEquals(Quantization.INT4, int4.quantization());
        assertEquals(2, int4.successfulRuns());
        assertEquals(1, int4.failedRuns());
        assertEquals(300.0, int4.averageLatencyMs(), 0.001);
        assertEquals(200.0, int4.minLatencyMs(), 0.001);
        assertEquals(400.0, int4.maxLatencyMs(), 0.001);
        assertTrue(int4.p95LatencyMs() >= 380 && int4.p95LatencyMs() <= 400);
        assertEquals(986.0, int4.modelSizeMb(), 0.001);
    }

    @Test
    void handlesQuantizationWithoutRuns() {
        var summaries = BenchmarkMetricsAggregator.generateSummaries(
            List.of(), List.of(Quantization.FP16), Map.of());
        assertEquals(1, summaries.size());
        assertEquals(0, summaries.get(0).successfulRuns());
        assertNull(summaries.get(0).averageLatencyMs());
    }
}
