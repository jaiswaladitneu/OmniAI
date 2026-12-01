// Import icons for the benchmark results panel
import { BarChart3, Trophy } from "lucide-react";

// Import benchmark summary type
import type {
  BenchmarkSummary,
} from "../../types/benchmark";

// Define component properties
interface Props {
  summaries: BenchmarkSummary[];
}

// Format numeric metrics safely
function formatMetric(
  value: number | null,
  unit: string = "",
  decimals: number = 2
): string {

  // Display unavailable metrics as a dash
  if (value === null || !Number.isFinite(value)) {
    return "—";
  }

  // Format the numeric value with its unit
  return `${value.toFixed(decimals)} ${unit}`.trim();
}

// Calculate percentage reduction relative to FP16
function calculateReduction(
  baseline: number | null,
  current: number | null
): number | null {

  // Prevent invalid calculations and division by zero
  if (
    baseline === null ||
    current === null ||
    baseline <= 0
  ) {
    return null;
  }

  // Calculate percentage reduction
  return ((baseline - current) / baseline) * 100;
}

// Calculate percentage improvement relative to FP16
function calculateImprovement(
  baseline: number | null,
  current: number | null
): number | null {

  // Prevent invalid calculations
  if (
    baseline === null ||
    current === null ||
    baseline <= 0
  ) {
    return null;
  }

  // Calculate percentage improvement
  return ((current - baseline) / baseline) * 100;
}

// Define the benchmark results component
export default function BenchmarkResults({
  summaries,
}: Props) {

  // Display an empty state when no results exist
  if (summaries.length === 0) {
    return (
      <section className="benchmark-panel">

        <div className="benchmark-panel-heading">
          <BarChart3 size={20} />
          <h3>Benchmark Results</h3>
        </div>

        <div className="benchmark-empty-state">
          <BarChart3 size={32} />

          <h4>No Benchmark Results</h4>

          <p>
            Complete a benchmark experiment to compare
            model inference performance.
          </p>
        </div>

      </section>
    );
  }

  // Define the preferred model display order
  const modelOrder = ["FP16", "INT8", "INT4"];

  // Sort results without modifying the original array
  const sortedSummaries = [...summaries].sort(
    (first, second) =>
      modelOrder.indexOf(first.quantization) -
      modelOrder.indexOf(second.quantization)
  );

  // Identify FP16 as the comparison baseline
  const baseline = sortedSummaries.find(
    (summary) => summary.quantization === "FP16"
  );

  // Find the model with the lowest average latency
  const fastestModel = sortedSummaries
    .filter(
      (summary) => summary.averageLatencyMs !== null
    )
    .reduce<BenchmarkSummary | null>(
      (best, current) => {

        if (
          best === null ||
          current.averageLatencyMs! <
            best.averageLatencyMs!
        ) {
          return current;
        }

        return best;
      },
      null
    );

  // Find the model with the highest throughput
  const highestThroughput = sortedSummaries
    .filter(
      (summary) =>
        summary.averageTokensPerSecond !== null
    )
    .reduce<BenchmarkSummary | null>(
      (best, current) => {

        if (
          best === null ||
          current.averageTokensPerSecond! >
            best.averageTokensPerSecond!
        ) {
          return current;
        }

        return best;
      },
      null
    );

  // Define the metrics displayed in the comparison table
  const metrics = [
    {
      label: "Measured Runs",
      getValue: (s: BenchmarkSummary) =>
        formatMetric(s.totalRuns, "", 0),
    },
    {
      label: "Successful Runs",
      getValue: (s: BenchmarkSummary) =>
        formatMetric(s.successfulRuns, "", 0),
    },
    {
      label: "Failed Runs",
      getValue: (s: BenchmarkSummary) =>
        formatMetric(s.failedRuns, "", 0),
    },
    {
      label: "Average Latency",
      getValue: (s: BenchmarkSummary) =>
        formatMetric(s.averageLatencyMs, "ms"),
    },
    {
      label: "Median Latency",
      getValue: (s: BenchmarkSummary) =>
        formatMetric(s.medianLatencyMs, "ms"),
    },
    {
      label: "Minimum Latency",
      getValue: (s: BenchmarkSummary) =>
        formatMetric(s.minLatencyMs, "ms"),
    },
    {
      label: "Maximum Latency",
      getValue: (s: BenchmarkSummary) =>
        formatMetric(s.maxLatencyMs, "ms"),
    },
    {
      label: "P95 Latency",
      getValue: (s: BenchmarkSummary) =>
        formatMetric(s.p95LatencyMs, "ms"),
    },
    {
      label: "Average TTFT",
      getValue: (s: BenchmarkSummary) =>
        formatMetric(s.averageTtftMs, "ms"),
    },
    {
      label: "Average TPOT",
      getValue: (s: BenchmarkSummary) =>
        formatMetric(s.averageTpotMs, "ms"),
    },
    {
      label: "Average Throughput",
      getValue: (s: BenchmarkSummary) =>
        formatMetric(
          s.averageTokensPerSecond,
          "tokens/s"
        ),
    },
    {
      label: "Average Completion Tokens",
      getValue: (s: BenchmarkSummary) =>
        formatMetric(s.averageCompletionTokens, "", 1),
    },
    {
      label: "Model Storage Size",
      getValue: (s: BenchmarkSummary) =>
        formatMetric(s.modelSizeMb, "MB"),
    },
    {
      label: "Runtime Memory Usage",
      getValue: (s: BenchmarkSummary) =>
        formatMetric(s.averageMemoryUsageMb, "MB"),
    },
    {
      label: "Accuracy Score",
      getValue: (s: BenchmarkSummary) =>
        formatMetric(s.accuracyScore),
    },
    {
      label: "Latency Reduction vs FP16",
      getValue: (s: BenchmarkSummary) =>
        formatMetric(
          calculateReduction(
            baseline?.averageLatencyMs ?? null,
            s.averageLatencyMs
          ),
          "%"
        ),
    },
    {
      label: "Throughput Improvement vs FP16",
      getValue: (s: BenchmarkSummary) =>
        formatMetric(
          calculateImprovement(
            baseline?.averageTokensPerSecond ?? null,
            s.averageTokensPerSecond
          ),
          "%"
        ),
    },
    {
      label: "Storage Reduction vs FP16",
      getValue: (s: BenchmarkSummary) =>
        formatMetric(
          calculateReduction(
            baseline?.modelSizeMb ?? null,
            s.modelSizeMb
          ),
          "%"
        ),
    },
  ];

  // Render benchmark comparison results
  return (
    <section className="benchmark-panel">

      {/* Panel heading */}
      <div className="benchmark-panel-heading">
        <BarChart3 size={20} />
        <h3>Benchmark Results</h3>
      </div>

      {/* Performance highlights */}
      <div className="benchmark-result-highlights">

        {/* Lowest average latency */}
        <div className="benchmark-highlight-card">

          <Trophy size={20} />

          <span>Lowest Average Latency</span>

          <strong>
            {fastestModel?.quantization ?? "—"}
          </strong>

          <small>
            {formatMetric(
              fastestModel?.averageLatencyMs ?? null,
              "ms"
            )}
          </small>

        </div>

        {/* Highest average throughput */}
        <div className="benchmark-highlight-card">

          <Trophy size={20} />

          <span>Highest Throughput</span>

          <strong>
            {highestThroughput?.quantization ?? "—"}
          </strong>

          <small>
            {formatMetric(
              highestThroughput
                ?.averageTokensPerSecond ?? null,
              "tokens/s"
            )}
          </small>

        </div>

      </div>

      {/* Scrollable model comparison table */}
      <div className="benchmark-table-wrapper">

        <table className="benchmark-results-table">

          {/* Table column headings */}
          <thead>
            <tr>

              <th scope="col">Metric</th>

              {sortedSummaries.map((summary) => (
                <th
                  scope="col"
                  key={summary.quantization}
                >

                  {summary.quantization}

                  {summary.quantization === "FP16" && (
                    <small>Baseline</small>
                  )}

                </th>
              ))}

            </tr>
          </thead>

          {/* Table metric values */}
          <tbody>

            {metrics.map((metric) => (
              <tr key={metric.label}>

                <th scope="row">{metric.label}</th>

                {sortedSummaries.map((summary) => (
                  <td key={summary.quantization}>

                    {metric.getValue(summary)}

                  </td>
                ))}

              </tr>
            ))}

          </tbody>

        </table>

      </div>

      {/* Explain benchmark measurement methodology */}
      <div className="benchmark-info">

        Performance averages exclude warm-up and failed
        inference runs. Review successful and failed run
        counts when comparing models.

      </div>

      {/* Explain unavailable FP16 comparisons */}
      {!baseline && (
        <div className="benchmark-info">

          FP16 was not included in this experiment.
          Baseline improvement percentages are unavailable.

        </div>
      )}

      {/* Explain unavailable measurements */}
      <div className="benchmark-info">

        Model storage size and runtime memory usage
        are separate measurements. Unavailable metrics
        are displayed as a dash.

      </div>

    </section>
  );
}