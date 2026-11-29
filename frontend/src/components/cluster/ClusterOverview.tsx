import {
  Server,
  Network,
  CheckCircle2,
  AlertCircle,
  Crown,
} from "lucide-react";

import type { ClusterInfo } from "../../types/cluster";

interface Props {
  cluster: ClusterInfo;
}

export default function ClusterOverview({ cluster }: Props) {
  const isHealthy =
    cluster.selfStatus === "Up" &&
    cluster.totalNodes > 0 &&
    cluster.unreachableNodes === 0;

  return (
    <section className="cluster-section">
      <div className="cluster-section-header">
        <div>
          <h2>Cluster Overview</h2>
          <p>Real-time Akka cluster membership and health</p>
        </div>

        <span
          className={`cluster-status ${
            isHealthy ? "healthy" : "degraded"
          }`}
        >
          {isHealthy ? (
            <CheckCircle2 size={16} />
          ) : (
            <AlertCircle size={16} />
          )}

          {isHealthy ? "Healthy" : "Degraded"}
        </span>
      </div>

      <div className="cluster-metric-grid">
        <div className="cluster-metric-card">
          <div className="cluster-metric-label">
            <Server size={18} />
            <span>Total Nodes</span>
          </div>
          <strong>{cluster.totalNodes}</strong>
          <small>Cluster members</small>
        </div>

        <div className="cluster-metric-card">
          <div className="cluster-metric-label">
            <CheckCircle2 size={18} />
            <span>Reachable Nodes</span>
          </div>
          <strong className="metric-success">
            {cluster.reachableNodes}
          </strong>
          <small>Reachable cluster members</small>
        </div>

        <div className="cluster-metric-card">
          <div className="cluster-metric-label">
            <AlertCircle size={18} />
            <span>Unreachable Nodes</span>
          </div>
          <strong
            className={
              cluster.unreachableNodes > 0
                ? "metric-error"
                : "metric-success"
            }
          >
            {cluster.unreachableNodes}
          </strong>
          <small>Unreachable cluster members</small>
        </div>

        <div className="cluster-metric-card">
          <div className="cluster-metric-label">
            <Network size={18} />
            <span>Node Status</span>
          </div>
          <strong>{cluster.selfStatus}</strong>
          <small>Current node membership</small>
        </div>
      </div>

      <div className="cluster-details">
        <div className="cluster-detail-item">
          <span>Cluster Name</span>
          <strong>{cluster.clusterName}</strong>
        </div>

        <div className="cluster-detail-item">
          <span>Node Address</span>
          <strong>{cluster.selfAddress}</strong>
        </div>

        <div className="cluster-detail-item">
          <span>
            <Crown size={16} /> Cluster Leader
          </span>
          <strong>{cluster.leader ?? "Not elected"}</strong>
        </div>
      </div>
    </section>
  );
}