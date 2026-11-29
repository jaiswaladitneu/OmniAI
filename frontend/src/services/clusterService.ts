import axios from "axios";

import type {
  ClusterInfo,
  InferenceStats,
  ClusterDashboardData,
} from "../types/cluster";

const clusterApi = axios.create({
  baseURL:
    import.meta.env.VITE_API_BASE_URL ||
    "http://127.0.0.1:8080",

  timeout: 10000,

  headers: {
    Accept: "application/json",
  },
});

export async function getClusterInfo(
  signal?: AbortSignal
): Promise<ClusterInfo> {
  const response = await clusterApi.get<ClusterInfo>(
    "/api/v1/cluster",
    { signal }
  );

  return response.data;
}

export async function getInferenceMetrics(
  signal?: AbortSignal
): Promise<InferenceStats> {
  const response = await clusterApi.get<InferenceStats>(
    "/api/v1/metrics",
    { signal }
  );

  return response.data;
}

export async function getClusterDashboardData(
  signal?: AbortSignal
): Promise<ClusterDashboardData> {
  const [cluster, metrics] = await Promise.all([
    getClusterInfo(signal),
    getInferenceMetrics(signal),
  ]);

  return {
    cluster,
    metrics,
    fetchedAt: new Date().toISOString(),
  };
}