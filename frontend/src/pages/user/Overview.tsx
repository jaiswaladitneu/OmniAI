import { Link } from "react-router-dom";
import {
  MessageSquare,
  FileSearch,
  Database,
  Search,
  Bot,
  Workflow,
} from "lucide-react";

const features = [
  {
    title: "AI Playground",
    description:
      "Interact with LLMs and explore different model configurations.",
    icon: MessageSquare,
    path: "/playground",
  },
  {
    title: "Document Intelligence",
    description:
      "Upload, summarize and analyze enterprise documents.",
    icon: FileSearch,
    path: "/documents",
  },
  {
    title: "Data Analysis",
    description:
      "Explore datasets and generate intelligent insights.",
    icon: Database,
    path: "/data-analysis",
  },
  {
    title: "Deep Research",
    description:
      "Perform multi-step research with supporting evidence.",
    icon: Search,
    path: "/research",
  },
  {
    title: "AI Agents",
    description:
      "Build specialized agents for your business requirements.",
    icon: Bot,
    path: "/agents",
  },
  {
    title: "Workflows",
    description:
      "Automate complex tasks using coordinated AI agents.",
    icon: Workflow,
    path: "/workflows",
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