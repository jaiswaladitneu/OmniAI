import {
  LayoutDashboard,
  MessageSquare,
  Database,
  FlaskConical,
  Network,
} from "lucide-react";

// Only modules that are fully implemented end to end
export const userNavigation = [
  { label: "Overview", path: "/", icon: LayoutDashboard },
  { label: "AI Playground", path: "/playground", icon: MessageSquare },
  { label: "Data Analysis", path: "/data-analysis", icon: Database },
];

export const adminNavigation = [
  { label: "Experiments", path: "/admin/experiments", icon: FlaskConical },
  { label: "Akka Cluster", path: "/admin/cluster", icon: Network },
];
