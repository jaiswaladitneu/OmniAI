import { useEffect, useState } from "react";

import {
  Network,
  RefreshCw,
  AlertCircle,
  Clock,
} from "lucide-react";

import ClusterOverview from "../../components/cluster/ClusterOverview";
import InferenceStats from "../../components/cluster/InferenceStats";
import CoordinationPanel from "../../components/cluster/CoordinationPanel";
import ClusterMembers from "../../components/cluster/ClusterMembers";
import PerformanceCharts from "../../components/cluster/PerformanceCharts";

import {
  getClusterDashboardData,
} from "../../services/clusterService";

import type {
  ClusterDashboardData,
  PerformanceDataPoint,
} from "../../types/cluster";

import "../../styles/cluster.css";

const REFRESH_INTERVAL = 5000;
const MAX_HISTORY_POINTS = 120;

export default function AkkaCluster() {
  const [dashboard, setDashboard] =
    useState<ClusterDashboardData | null>(null);

  const [history, setHistory] =
    useState<PerformanceDataPoint[]>([]);

  const [isLoading, setIsLoading] = useState(true);

  const [error, setError] =
    useState<string | null>(null);

  const [autoRefresh, setAutoRefresh] =
    useState(true);

  const [refreshKey, setRefreshKey] =
    useState(0);

  useEffect(() => {
    const controller = new AbortController();

    let disposed = false;

    let timer: ReturnType<typeof setTimeout> | undefined;

    async function fetchDashboard() {
      setIsLoading(true);

      try {
        const data = await getClusterDashboardData(
          controller.signal
        );

        if (disposed) return;

        setDashboard(data);
        setError(null);

        const point: PerformanceDataPoint = {
          timestamp: data.fetchedAt,
          averageLatencyMs: data.metrics.averageLatencyMs,
          minLatencyMs: data.metrics.minLatencyMs,
          maxLatencyMs: data.metrics.maxLatencyMs,
          totalRequests: data.metrics.totalRequests,
          successfulRequests: data.metrics.successfulRequests,
          failedRequests: data.metrics.failedRequests,
          activeRequests: data.metrics.activeRequests,
        };

        setHistory((previous) => {
          const last = previous[previous.length - 1];

          // Reset history if backend counters reset.
          if (
            last &&
            point.totalRequests < last.totalRequests
          ) {
            return [point];
          }

          return [...previous, point].slice(
            -MAX_HISTORY_POINTS
          );
        });

      } catch {
        if (disposed) return;

        setError(
          "Unable to fetch Akka cluster metrics. " +
          "Please verify that the Akka backend is running on port 8080."
        );

      } finally {
        if (!disposed) {
          setIsLoading(false);

          if (autoRefresh) {
            timer = setTimeout(
              fetchDashboard,
              REFRESH_INTERVAL
            );
          }
        }
      }
    }

    void fetchDashboard();

    return () => {
      disposed = true;
      controller.abort();

      if (timer !== undefined) {
        clearTimeout(timer);
      }
    };

  }, [autoRefresh, refreshKey]);

  return (
    <div className="cluster-page">

      {/* Dashboard Header */}

      <div className="cluster-page-header">

        <div className="cluster-page-title">
          <div className="cluster-page-icon">
            <Network size={28} />
          </div>

          <div>
            <h1>Akka Cluster</h1>
            <p>
              Distributed actor orchestration and
              inference performance monitoring
            </p>
          </div>
        </div>

        <div className="cluster-header-actions">

          <button
            type="button"
            className={`cluster-refresh-toggle ${
              autoRefresh ? "enabled" : ""
            }`}
            onClick={() =>
              setAutoRefresh((previous) => !previous)
            }
            aria-pressed={autoRefresh}
          >
            <span className="cluster-live-dot" />

            {autoRefresh
              ? "Auto Refresh On"
              : "Auto Refresh Off"}
          </button>

          <button
            type="button"
            className="cluster-refresh-button"
            disabled={isLoading}
            onClick={() =>
              setRefreshKey((previous) => previous + 1)
            }
          >
            <RefreshCw
              size={16}
              className={isLoading ? "cluster-spinning" : ""}
            />

            Refresh
          </button>

        </div>
      </div>

      {/* Last Updated */}

      {dashboard && (
        <div className="cluster-last-updated">
          <Clock size={14} />

          Last updated:{" "}
          {new Date(
            dashboard.fetchedAt
          ).toLocaleTimeString()}

          {autoRefresh && (
            <span>· Refresh interval: 5 seconds</span>
          )}

          {error && <span>· Showing last available data</span>}
        </div>
      )}

      {/* Error State */}

      {error && (
        <div className="cluster-error-banner">
          <AlertCircle size={20} />

          <div>
            <strong>Connection Error</strong>
            <p>{error}</p>
          </div>

          <button
            type="button"
            disabled={isLoading}
            onClick={() =>
              setRefreshKey((previous) => previous + 1)
            }
          >
            Retry
          </button>
        </div>
      )}

      {/* Initial Loading State */}

      {isLoading && !dashboard && !error && (
        <div className="cluster-loading">
          <RefreshCw
            size={30}
            className="cluster-spinning"
          />

          <h3>Connecting to Akka Cluster</h3>

          <p>
            Fetching cluster membership and
            inference metrics...
          </p>
        </div>
      )}

      {/* Dashboard Components */}

      {dashboard && (
        <>
          <ClusterOverview
            cluster={dashboard.cluster}
          />

          <InferenceStats
            metrics={dashboard.metrics}
          />

          <PerformanceCharts
            history={history}
          />

          <CoordinationPanel />

          <ClusterMembers
            cluster={dashboard.cluster}
          />
        </>
      )}

    </div>
  );
}