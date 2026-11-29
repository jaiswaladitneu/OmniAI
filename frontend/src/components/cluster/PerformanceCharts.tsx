import {
  ResponsiveContainer,
  LineChart,
  Line,
  AreaChart,
  Area,
  CartesianGrid,
  XAxis,
  YAxis,
  Tooltip,
  Legend,
} from "recharts";

import type {
  PerformanceDataPoint,
} from "../../types/cluster";

interface Props {
  history: PerformanceDataPoint[];
}

export default function PerformanceCharts({ history }: Props) {
  const chartData = history.map((point) => {
    const hasCompletedRequests =
      point.successfulRequests + point.failedRequests > 0;

    return {
      ...point,
      time: new Date(point.timestamp).toLocaleTimeString(),
      averageLatencyMs: hasCompletedRequests
        ? point.averageLatencyMs
        : null,
      minLatencyMs: hasCompletedRequests
        ? point.minLatencyMs
        : null,
      maxLatencyMs: hasCompletedRequests
        ? point.maxLatencyMs
        : null,
    };
  });

  const tooltipStyle = {
    backgroundColor: "var(--bg-secondary)",
    border: "1px solid var(--border-color)",
    borderRadius: "8px",
    color: "var(--text-primary)",
  };

  return (
    <section className="cluster-section">

      <div className="cluster-section-header">
        <div>
          <h2>Performance Monitoring</h2>
          <p>
            Inference performance and request activity over time
          </p>
        </div>

        <span className="cluster-member-count">
          {history.length} Samples
        </span>
      </div>

      {history.length === 0 ? (
        <div className="cluster-chart-empty">
          Waiting for performance metrics...
        </div>
      ) : (
        <div className="cluster-chart-grid">

          {/* Latency Chart */}

          <div className="cluster-chart-card">

            <h3>Inference Latency</h3>

            <p>
              Cumulative average, minimum and maximum latency
            </p>

            <ResponsiveContainer width="100%" height={280}>
              <LineChart data={chartData}>

                <CartesianGrid
                  strokeDasharray="3 3"
                  stroke="var(--border-color)"
                />

                <XAxis
                  dataKey="time"
                  stroke="var(--text-secondary)"
                  fontSize={11}
                  minTickGap={30}
                />

                <YAxis
                  stroke="var(--text-secondary)"
                  fontSize={11}
                  unit=" ms"
                  domain={[0, "auto"]}
                />

                <Tooltip contentStyle={tooltipStyle} />

                <Legend />

                <Line
                  type="monotone"
                  dataKey="averageLatencyMs"
                  name="Average"
                  stroke="#6366f1"
                  strokeWidth={2}
                  dot={false}
                  isAnimationActive={false}
                />

                <Line
                  type="monotone"
                  dataKey="minLatencyMs"
                  name="Minimum"
                  stroke="#22c55e"
                  strokeWidth={2}
                  dot={false}
                  isAnimationActive={false}
                />

                <Line
                  type="monotone"
                  dataKey="maxLatencyMs"
                  name="Maximum"
                  stroke="#f59e0b"
                  strokeWidth={2}
                  dot={false}
                  isAnimationActive={false}
                />

              </LineChart>
            </ResponsiveContainer>

          </div>

          {/* Request Volume Chart */}

          <div className="cluster-chart-card">

            <h3>Request Volume</h3>

            <p>
              Cumulative total, successful and failed requests
            </p>

            <ResponsiveContainer width="100%" height={280}>
              <LineChart data={chartData}>

                <CartesianGrid
                  strokeDasharray="3 3"
                  stroke="var(--border-color)"
                />

                <XAxis
                  dataKey="time"
                  stroke="var(--text-secondary)"
                  fontSize={11}
                  minTickGap={30}
                />

                <YAxis
                  stroke="var(--text-secondary)"
                  fontSize={11}
                  allowDecimals={false}
                  domain={[0, "auto"]}
                />

                <Tooltip contentStyle={tooltipStyle} />

                <Legend />

                <Line
                  type="stepAfter"
                  dataKey="totalRequests"
                  name="Total"
                  stroke="#6366f1"
                  strokeWidth={2}
                  dot={false}
                  isAnimationActive={false}
                />

                <Line
                  type="stepAfter"
                  dataKey="successfulRequests"
                  name="Successful"
                  stroke="#22c55e"
                  strokeWidth={2}
                  dot={false}
                  isAnimationActive={false}
                />

                <Line
                  type="stepAfter"
                  dataKey="failedRequests"
                  name="Failed"
                  stroke="#ef4444"
                  strokeWidth={2}
                  dot={false}
                  isAnimationActive={false}
                />

              </LineChart>
            </ResponsiveContainer>

          </div>

          {/* Active Requests Chart */}

          <div className="cluster-chart-card cluster-chart-full">

            <h3>Active Inference Requests</h3>

            <p>
              Requests being processed at each sampling interval
            </p>

            <ResponsiveContainer width="100%" height={260}>
              <AreaChart data={chartData}>

                <defs>
                  <linearGradient
                    id="activeRequestGradient"
                    x1="0"
                    y1="0"
                    x2="0"
                    y2="1"
                  >
                    <stop
                      offset="5%"
                      stopColor="#6366f1"
                      stopOpacity={0.4}
                    />

                    <stop
                      offset="95%"
                      stopColor="#6366f1"
                      stopOpacity={0.02}
                    />
                  </linearGradient>
                </defs>

                <CartesianGrid
                  strokeDasharray="3 3"
                  stroke="var(--border-color)"
                />

                <XAxis
                  dataKey="time"
                  stroke="var(--text-secondary)"
                  fontSize={11}
                  minTickGap={30}
                />

                <YAxis
                  stroke="var(--text-secondary)"
                  fontSize={11}
                  allowDecimals={false}
                  domain={[0, "auto"]}
                />

                <Tooltip contentStyle={tooltipStyle} />

                <Legend />

                <Area
                  type="stepAfter"
                  dataKey="activeRequests"
                  name="Active Requests"
                  stroke="#6366f1"
                  strokeWidth={2}
                  fill="url(#activeRequestGradient)"
                  isAnimationActive={false}
                />

              </AreaChart>
            </ResponsiveContainer>

          </div>

        </div>
      )}

      <div className="cluster-note">
        Metrics are sampled every five seconds when monitoring
        is active. Chart history is maintained in the browser
        during the current dashboard session.
      </div>

    </section>
  );
}