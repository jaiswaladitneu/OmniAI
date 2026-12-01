// Import the chart panel icon
import { ChartColumnIncreasing } from "lucide-react";

// Import Recharts visualization components
import {
  BarChart,
  Bar,
  XAxis,
  YAxis,
  CartesianGrid,
  Tooltip,
  ResponsiveContainer,
  Cell,
} from "recharts";

// Import benchmark summary type
import type {
  BenchmarkSummary,
} from "../../types/benchmark";

// Define component properties
interface Props {
  summaries: BenchmarkSummary[];
}

// Assign a consistent color to each quantization level
const MODEL_COLORS: Record<string, string> = {
  FP16: "#64748b",
  INT8: "#3b82f6",
  INT4: "#16a34a",
};

// Define the structure of each chart data point
interface ChartDataPoint {
  quantization: string;
  value: number | null;
}

// Define reusable chart properties
interface MetricChartProps {
  title: string;
  description: string;
  unit: string;
  data: ChartDataPoint[];
}

// Define a reusable metric comparison chart
function MetricChart({
  title,
  description,
  unit,
  data,
}: MetricChartProps) {

  // Check whether any measured values are available
  const hasData = data.some(
    (item) =>
      item.value !== null &&
      Number.isFinite(item.value)
  );

  // Render the chart container
  return (
    <div className="benchmark-chart-card">

      {/* Chart heading */}
      <div className="benchmark-chart-heading">

        <h4>{title}</h4>

        <p>{description}</p>

      </div>

      {/* Display chart only when measurements exist */}
      {hasData ? (

        <ResponsiveContainer
          width="100%"
          height={260}
        >

          <BarChart
            data={data}
            margin={{
              top: 15,
              right: 15,
              left: 10,
              bottom: 10,
            }}
          >

            {/* Display horizontal grid lines */}
            <CartesianGrid
              strokeDasharray="3 3"
              vertical={false}
              stroke="var(--border-color)"
            />

            {/* Display quantization levels */}
            <XAxis
              dataKey="quantization"
              tick={{
                fill: "var(--text-secondary)",
                fontSize: 12,
              }}
              axisLine={false}
              tickLine={false}
            />

            {/* Display metric values */}
            <YAxis
              domain={[0, "auto"]}
              tick={{
                fill: "var(--text-secondary)",
                fontSize: 11,
              }}
              axisLine={false}
              tickLine={false}
              width={65}
            />

            {/* Display metric details on hover */}
            <Tooltip
              cursor={{
                fill: "var(--bg-hover)",
              }}
              contentStyle={{
                backgroundColor: "var(--bg-primary)",
                border: "1px solid var(--border-color)",
                borderRadius: "8px",
                color: "var(--text-primary)",
              }}
              labelStyle={{
                color: "var(--text-primary)",
              }}
              itemStyle={{
                color: "var(--text-primary)",
              }}
              formatter={(value) => [
                typeof value === "number"
                  ? `${value.toFixed(2)} ${unit}`
                  : "Unavailable",
                title,
              ]}
            />

            {/* Render the metric comparison bars */}
            <Bar
              dataKey="value"
              radius={[6, 6, 0, 0]}
              maxBarSize={70}
              isAnimationActive={false}
            >

              {/* Assign model-specific colors */}
              {data.map((item) => (
                <Cell
                  key={item.quantization}
                  fill={
                    MODEL_COLORS[item.quantization]
                    ?? "#64748b"
                  }
                />
              ))}

            </Bar>

          </BarChart>

        </ResponsiveContainer>

      ) : (

        // Display an empty state for unavailable metrics
        <div className="benchmark-chart-empty">

          <ChartColumnIncreasing size={30} />

          <p>No measurement available</p>

        </div>

      )}

    </div>
  );
}

// Define the main benchmark charts component
export default function BenchmarkCharts({
  summaries,
}: Props) {

  // Display an empty state before benchmark execution
  if (summaries.length === 0) {
    return (
      <section className="benchmark-panel">

        <div className="benchmark-panel-heading">

          <ChartColumnIncreasing size={20} />

          <h3>Performance Comparison</h3>

        </div>

        <div className="benchmark-empty-state">

          <ChartColumnIncreasing size={32} />

          <h4>No Performance Data</h4>

          <p>
            Run a benchmark experiment to visualize
            model performance.
          </p>

        </div>

      </section>
    );
  }

  // Define the preferred quantization order
  const modelOrder = ["FP16", "INT8", "INT4"];

  // Sort summaries without modifying the original array
  const sortedSummaries = [...summaries].sort(
    (first, second) =>
      modelOrder.indexOf(first.quantization) -
      modelOrder.indexOf(second.quantization)
  );

  // Convert benchmark summaries into chart data
  const createChartData = (
    selector: (
      summary: BenchmarkSummary
    ) => number | null
  ): ChartDataPoint[] => {

    return sortedSummaries.map((summary) => {

      // Extract the requested metric
      const value = selector(summary);

      // Return the quantization and measured value
      return {
        quantization: summary.quantization,
        value:
          value !== null && Number.isFinite(value)
            ? value
            : null,
      };
    });
  };

  // Prepare average latency chart data
  const latencyData = createChartData(
    (summary) => summary.averageLatencyMs
  );

  // Prepare generation throughput chart data
  const throughputData = createChartData(
    (summary) => summary.averageTokensPerSecond
  );

  // Prepare Time to First Token chart data
  const ttftData = createChartData(
    (summary) => summary.averageTtftMs
  );

  // Prepare Time Per Output Token chart data
  const tpotData = createChartData(
    (summary) => summary.averageTpotMs
  );

  // Prepare model storage size chart data
  const storageData = createChartData(
    (summary) => summary.modelSizeMb
  );

  // Prepare runtime memory consumption chart data
  const memoryData = createChartData(
    (summary) => summary.averageMemoryUsageMb
  );

  // Render all benchmark comparison charts
  return (
    <section className="benchmark-panel">

      {/* Main panel heading */}
      <div className="benchmark-panel-heading">

        <ChartColumnIncreasing size={20} />

        <h3>Performance Comparison</h3>

      </div>

      {/* Display quantization color legend */}
      <div className="benchmark-chart-legend">

        {sortedSummaries.map((summary) => (

          <div
            className="benchmark-legend-item"
            key={summary.quantization}
          >

            <span
              className="benchmark-legend-dot"
              style={{
                backgroundColor:
                  MODEL_COLORS[summary.quantization],
              }}
            />

            <span>{summary.quantization}</span>

          </div>

        ))}

      </div>

      {/* Display charts in a responsive grid */}
      <div className="benchmark-charts-grid">

        {/* Average latency comparison */}
        <MetricChart
          title="Average Latency"
          description="Lower is better"
          unit="ms"
          data={latencyData}
        />

        {/* Generation throughput comparison */}
        <MetricChart
          title="Generation Throughput"
          description="Higher is better"
          unit="tokens/s"
          data={throughputData}
        />

        {/* Time to First Token comparison */}
        <MetricChart
          title="Time to First Token"
          description="Lower is better"
          unit="ms"
          data={ttftData}
        />

        {/* Time Per Output Token comparison */}
        <MetricChart
          title="Time Per Output Token"
          description="Lower is better · Estimated"
          unit="ms"
          data={tpotData}
        />

        {/* Model storage size comparison */}
        <MetricChart
          title="Model Storage Size"
          description="Model footprint on disk"
          unit="MB"
          data={storageData}
        />

        {/* Runtime memory usage comparison */}
        <MetricChart
          title="Runtime Memory Usage"
          description="Measured memory during inference"
          unit="MB"
          data={memoryData}
        />

      </div>

      {/* Explain the chart measurement methodology */}
      <div className="benchmark-info">

        Charts use aggregated measurements from
        successful benchmark runs. Warm-up runs are
        excluded. Missing measurements are not
        treated as zero.

      </div>

    </section>
  );
}