import {
  Server,
  Crown,
  CheckCircle2,
  XCircle,
} from "lucide-react";

import type { ClusterInfo } from "../../types/cluster";

interface Props {
  cluster: ClusterInfo;
}

export default function ClusterMembers({ cluster }: Props) {
  return (
    <section className="cluster-section">

      <div className="cluster-section-header">
        <div>
          <h2>Cluster Members</h2>
          <p>Live membership information from Akka Cluster</p>
        </div>

        <span className="cluster-member-count">
          {cluster.totalNodes}{" "}
          {cluster.totalNodes === 1 ? "Node" : "Nodes"}
        </span>
      </div>

      <div className="cluster-table-wrapper">
        <table className="cluster-table">

          <thead>
            <tr>
              <th>Node Address</th>
              <th>Status</th>
              <th>Reachability</th>
              <th>Roles</th>
              <th>Leader</th>
            </tr>
          </thead>

          <tbody>
            {cluster.members.length === 0 ? (
              <tr>
                <td colSpan={5}>
                  No cluster members available.
                </td>
              </tr>
            ) : (
              cluster.members.map((member) => {
                const isLeader =
                  member.address === cluster.leader;

                return (
                  <tr key={member.address}>

                    <td>
                      <div className="cluster-node-address">
                        <Server size={18} />

                        <div>
                          <strong>{member.address}</strong>

                          {member.self && (
                            <small>Current Node</small>
                          )}
                        </div>
                      </div>
                    </td>

                    <td>
                      <span
                        className={`cluster-status ${
                          member.status === "Up"
                            ? "healthy"
                            : "degraded"
                        }`}
                      >
                        {member.status}
                      </span>
                    </td>

                    <td>
                      <span
                        className={`cluster-reachability ${
                          member.reachable
                            ? "metric-success"
                            : "metric-error"
                        }`}
                      >
                        {member.reachable ? (
                          <CheckCircle2 size={16} />
                        ) : (
                          <XCircle size={16} />
                        )}

                        {member.reachable
                          ? "Reachable"
                          : "Unreachable"}
                      </span>
                    </td>

                    <td>
                      <div className="cluster-roles">
                        {member.roles.length === 0
                          ? "—"
                          : member.roles.map((role) => (
                              <span
                                key={role}
                                className="cluster-role"
                              >
                                {role}
                              </span>
                            ))}
                      </div>
                    </td>

                    <td>
                      {isLeader ? (
                        <span className="cluster-leader">
                          <Crown size={16} />
                          Leader
                        </span>
                      ) : (
                        "—"
                      )}
                    </td>

                  </tr>
                );
              })
            )}
          </tbody>

        </table>
      </div>

    </section>
  );
}