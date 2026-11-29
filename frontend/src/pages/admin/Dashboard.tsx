import {
  Activity,
  Cpu,
  Clock,
  Network,
  Layers,
  DollarSign,
} from "lucide-react";

const metrics = [
  { label: "Total Requests", icon: Activity },
  { label: "Active Models", icon: Layers },
  { label: "Average Latency", icon: Clock },
  { label: "GPU Utilization", icon: Cpu },
  { label: "Akka Cluster Nodes", icon: Network },
  { label: "Inference Cost", icon: DollarSign },
];

export default function Dashboard() {
  return (
    <>
      <div className="page-heading">
        <h1>Administration Dashboard</h1>

        <p>
          Monitor AI models, inference performance
          and distributed infrastructure.
        </p>
      </div>

      <div className="feature-grid">
        {metrics.map((metric) => (
          <div
            className="feature-card"
            key={metric.label}
          >
            <div className="feature-icon">
              <metric.icon size={22} />
            </div>

            <p>{metric.label}</p>

            <h2>—</h2>

            <p>Awaiting backend connection</p>
          </div>
        ))}
      </div>
    </>
  );
}