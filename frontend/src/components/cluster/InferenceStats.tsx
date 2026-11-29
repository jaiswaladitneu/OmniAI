import {
  Activity,
  CheckCircle2,
  XCircle,
  Clock,
  Timer,
  TrendingUp,
  TrendingDown,
  Cpu,
} from "lucide-react";

import type {
  InferenceStats as InferenceStatsType,
} from "../../types/cluster";

interface Props {
  metrics: InferenceStatsType;
}

export default function InferenceStats({ metrics }: Props) {
  const completedRequests =
    metrics.successfulRequests + metrics.failedRequests;

  const formatLatency = (value: number) =>
    completedRequests > 0
      ? `${value.toFixed(1)} ms`
      : "—";

  const cards = [
    {
      label: "Total Requests",
      value: metrics.totalRequests.toLocaleString(),
      icon: Activity,
      description: "All inference requests",
      color: "",
    },
    {
      label: "Successful Requests",
      value: metrics.successfulRequests.toLocaleString(),
      icon: CheckCircle2,
      description: "Successfully completed",
      color: "metric-success",
    },
    {
      label: "Failed Requests",
      value: metrics.failedRequests.toLocaleString(),
      icon: XCircle,
      description: "Failed inference requests",
      color: metrics.failedRequests > 0
        ? "metric-error"
        : "",
    },
    {
      label: "Active Requests",
      value: metrics.activeRequests.toLocaleString(),
      icon: Cpu,
      description: "Currently processing",
      color: "",
    },
    {
      label: "Average Latency",
      value: formatLatency(metrics.averageLatencyMs),
      icon: Clock,
      description: "Average completed request time",
      color: "",
    },
    {
      label: "Minimum Latency",
      value: formatLatency(metrics.minLatencyMs),
      icon: TrendingDown,
      description: "Fastest completed request",
      color: "",
    },
    {
      label: "Maximum Latency",
      value: formatLatency(metrics.maxLatencyMs),
      icon: TrendingUp,
      description: "Slowest completed request",
      color: "",
    },
    {
      label: "Success Rate",
      value: completedRequests > 0
        ? `${metrics.successRate.toFixed(1)}%`
        : "—",
      icon: Timer,
      description: "Successful completed requests",
      color: "",
    },
  ];

  return (
    <section className="cluster-section">
      <div className="cluster-section-header">
        <div>
          <h2>Inference Statistics</h2>
          <p>Request metrics collected by the Metrics Actor</p>
        </div>
      </div>

      <div className="cluster-metric-grid">
        {cards.map((card) => {
          const Icon = card.icon;

          return (
            <div
              className="cluster-metric-card"
              key={card.label}
            >
              <div className="cluster-metric-label">
                <Icon size={18} />
                <span>{card.label}</span>
              </div>

              <strong className={card.color}>
                {card.value}
              </strong>

              <small>{card.description}</small>
            </div>
          );
        })}
      </div>
    </section>
  );
}