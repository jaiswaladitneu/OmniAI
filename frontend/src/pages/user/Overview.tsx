import { Link } from "react-router-dom";
import {
  MessageSquare,
  Database,
  FlaskConical,
  Network,
} from "lucide-react";

const features = [
  {
    title: "AI Playground",
    description:
      "Streaming chat with Qwen2.5. Akka keeps each session's history, " +
      "fits it to the context window and admits requests through the inference gate.",
    icon: MessageSquare,
    path: "/playground",
  },
  {
    title: "Data Analysis",
    description:
      "Upload CSV or Excel files, explore statistics and charts, and ask " +
      "the LLM questions answered from the dataset's summary statistics.",
    icon: Database,
    path: "/data-analysis",
  },
  {
    title: "Quantization Experiments",
    description:
      "Benchmark FP16, INT8 and INT4 models. Akka plans and runs every " +
      "inference with exclusive gate access, retries failures and persists results.",
    icon: FlaskConical,
    path: "/admin/experiments",
  },
  {
    title: "Akka Cluster",
    description:
      "Live view of the singleton coordinators, gate leases, queue and " +
      "inference metrics.",
    icon: Network,
    path: "/admin/cluster",
  },
];

export default function Overview() {
  return (
    <>
      <div className="page-heading">
        <h1>Welcome to OmniAI</h1>

        <p>
          One intelligent platform for your enterprise
          AI workflows.
        </p>
      </div>

      <div className="feature-grid">
        {features.map((feature) => (
          <Link
            to={feature.path}
            className="feature-card"
            key={feature.title}
          >
            <div className="feature-icon">
              <feature.icon size={22} />
            </div>

            <h3>{feature.title}</h3>
            <p>{feature.description}</p>
          </Link>
        ))}
      </div>
    </>
  );
}