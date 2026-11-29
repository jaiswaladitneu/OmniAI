import {
  LayoutDashboard,
  MessageSquare,
  Files,
  Database,
  Search,
  Bot,
  Workflow,
  FileText,
  Activity,
  Layers,
  GitBranch,
  Cpu,
  ClipboardCheck,
  FlaskConical,
  Terminal,
  Network,
  ChartBar,
  Settings,
} from "lucide-react";

export const userNavigation = [
  { label: "Overview", path: "/", icon: LayoutDashboard },
  { label: "AI Playground", path: "/playground", icon: MessageSquare },
  { label: "Documents", path: "/documents", icon: Files },
  { label: "Data Analysis", path: "/data-analysis", icon: Database },
  { label: "Deep Research", path: "/research", icon: Search },
  { label: "AI Agents", path: "/agents", icon: Bot },
  { label: "Workflows", path: "/workflows", icon: Workflow },
  { label: "Reports", path: "/reports", icon: FileText },
];

export const adminNavigation = [
  { label: "Dashboard", path: "/admin", icon: Activity },
  { label: "Model Management", path: "/admin/models", icon: Layers },
  { label: "Model Routing", path: "/admin/routing", icon: GitBranch },
  { label: "Inference Metrics", path: "/admin/inference", icon: Cpu },
  { label: "Evaluation", path: "/admin/evaluation", icon: ClipboardCheck },
  { label: "Experiments", path: "/admin/experiments", icon: FlaskConical },
  { label: "Application Logs", path: "/admin/logs", icon: Terminal },
  { label: "Akka Cluster", path: "/admin/cluster", icon: Network },
  { label: "Cost Analytics", path: "/admin/cost", icon: ChartBar },
  { label: "Settings", path: "/admin/settings", icon: Settings },
];