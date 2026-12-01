// Import the activity icon for the metrics panel
import { Activity } from "lucide-react";

// Import the inference metrics type
import type {
  InferenceMetrics,
} from "../../types/playground";

// Define the component properties
interface Props {
  metrics: InferenceMetrics;
}

// Define the inference metrics component
export default function MetricsPanel({
  metrics,
}: Props) {

  // Define the metrics displayed in the dashboard
  const items = [

    // Total inference response time
    {
      label: "Total Latency",
      value: metrics.latency,
      unit: "ms",
    },

    // Time required to receive the first token
    {
      label: "Time to First Token",
      value: metrics.ttft,
      unit: "ms",
    },

    // NEW: Estimated average time per output token
    {
      label: "Time Per Output Token",
      value: metrics.tpot,
      unit: "ms",
    },

    // Number of tokens generated per second
    {
      label: "Throughput",
      value: metrics.tokensPerSecond,
      unit: "tokens/s",
    },

    // Time required to retrieve relevant documents
    {
      label: "Retrieval Latency",
      value: metrics.retrievalLatency,
      unit: "ms",
    },

    // Number of tokens in the input prompt
    {
      label: "Prompt Tokens",
      value: metrics.promptTokens,
      unit: "",
    },

    // Number of generated output tokens
    {
      label: "Completion Tokens",
      value: metrics.completionTokens,
      unit: "",
    },

    // Runtime model memory consumption
    {
      label: "Memory Usage",
      value: metrics.memoryUsage,
      unit: "MB",
    },
  ];

  // Render the inference metrics panel
  return (
    <section className="playground-panel">

      {/* Panel heading */}
      <div className="panel-heading">
        <Activity size={18} />
        <h3>Inference Metrics</h3>
      </div>

      {/* Render each inference metric */}
      {items.map((item) => (
        <div className="metric-row" key={item.label}>

          {/* Metric name */}
          <span>{item.label}</span>

          {/* Display the value when available */}
          <strong>
            {item.value == null
              ? "—"
              : `${item.value.toFixed(
                  item.unit === "" ? 0 : 1
                )} ${item.unit}`.trim()}
          </strong>

        </div>
      ))}

      {/* Explain when metrics become available */}
      <div className="metrics-note">
        TTFT appears when generation begins.
        Final metrics appear after model execution.
      </div>

    </section>
  );
}