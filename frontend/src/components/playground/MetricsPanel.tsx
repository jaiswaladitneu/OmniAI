import { Activity } from "lucide-react";
import type {
  InferenceMetrics,
} from "../../types/playground";

interface Props {
  metrics: InferenceMetrics;
}

export default function MetricsPanel({
  metrics,
}: Props) {
  const items = [
    {
      label: "Total Latency",
      value: metrics.latency,
      unit: "ms",
    },
    {
      label: "Time to First Token",
      value: metrics.ttft,
      unit: "ms",
    },
    {
      label: "Throughput",
      value: metrics.tokensPerSecond,
      unit: "tokens/s",
    },
    {
      label: "Retrieval Latency",
      value: metrics.retrievalLatency,
      unit: "ms",
    },
    {
      label: "Prompt Tokens",
      value: metrics.promptTokens,
      unit: "",
    },
    {
      label: "Completion Tokens",
      value: metrics.completionTokens,
      unit: "",
    },
    {
      label: "Memory Usage",
      value: metrics.memoryUsage,
      unit: "MB",
    },
  ];

  return (
    <section className="playground-panel">
      <div className="panel-heading">
        <Activity size={18} />
        <h3>Inference Metrics</h3>
      </div>

      {items.map((item) => (
        <div className="metric-row" key={item.label}>
          <span>{item.label}</span>

          <strong>
            {item.value === null
              ? "—"
              : `${item.value.toFixed(1)} ${item.unit}`}
          </strong>
        </div>
      ))}

      <div className="metrics-note">
        Metrics will appear after model execution.
      </div>
    </section>
  );
}