export interface ClusterMember {
  address: string;
  status: string;
  reachable: boolean;
  roles: string[];
  self: boolean;
}

export interface ClusterInfo {
  clusterName: string;
  selfAddress: string;
  selfStatus: string;
  leader: string | null;
  totalNodes: number;
  reachableNodes: number;
  unreachableNodes: number;
  members: ClusterMember[];
}

export interface InferenceStats {
  totalRequests: number;
  successfulRequests: number;
  failedRequests: number;
  activeRequests: number;
  averageLatencyMs: number;
  minLatencyMs: number;
  maxLatencyMs: number;
  successRate: number;
}

export interface PerformanceDataPoint {
  timestamp: string;
  averageLatencyMs: number;
  minLatencyMs: number;
  maxLatencyMs: number;
  totalRequests: number;
  successfulRequests: number;
  failedRequests: number;
  activeRequests: number;
}

export interface ClusterDashboardData {
  cluster: ClusterInfo;
  metrics: InferenceStats;
  fetchedAt: string;
}