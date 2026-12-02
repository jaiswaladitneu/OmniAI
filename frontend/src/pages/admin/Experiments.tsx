// Import React hooks
import { useEffect, useRef, useState } from "react";

// Import dashboard icons
import {
  FlaskConical,
  Layers,
  Activity,
  CheckCircle2,
} from "lucide-react";

// Import benchmark components
import BenchmarkConfiguration from "../../components/experiments/BenchmarkConfiguration";
import BenchmarkProgress from "../../components/experiments/BenchmarkProgress";
import BenchmarkResults from "../../components/experiments/BenchmarkResults";
import BenchmarkCharts from "../../components/experiments/BenchmarkCharts";
import BenchmarkHistory from "../../components/experiments/BenchmarkHistory";

// Import benchmark data types
import type {
  BenchmarkConfig,
  BenchmarkExperiment,
} from "../../types/benchmark";

// Import backend API functions
import {
  startBenchmark,
  listBenchmarks,
  cancelBenchmark,
  deleteBenchmark,
} from "../../services/benchmarkService";

// Import dashboard styles
import "../../styles/experiments.css";

export default function Experiments() {

  // Store benchmark experiments
  const [experiments, setExperiments] =
    useState<BenchmarkExperiment[]>([]);

  // Store selected experiment ID
  const [selectedId, setSelectedId] =
    useState<string | null>(null);

  // Store dashboard errors
  const [error, setError] =
    useState<string | null>(null);

  // Track initial loading
  const [isLoading, setIsLoading] =
    useState(true);

  // Track benchmark start request
  const [isStarting, setIsStarting] =
    useState(false);

  // Prevent overlapping mutations and polling
  const mutationInProgress = useRef(false);

  // Invalidate outdated polling responses
  const revision = useRef(0);

  // Find selected experiment
  const selectedExperiment =
    experiments.find(
      (experiment) => experiment.id === selectedId
    ) ?? null;

  // Find active experiment
  const activeExperiment =
    experiments.find(
      (experiment) =>
        experiment.status === "running" ||
        experiment.status === "pending"
    ) ?? null;

  // Determine whether a benchmark is running
  const isRunning =
    activeExperiment !== null || isStarting;

  // Load experiment history and poll backend
  useEffect(() => {

    let disposed = false;

    let timer: ReturnType<typeof setTimeout>;

    const refreshExperiments = async () => {

      const currentRevision = revision.current;

      try {

        // Avoid polling during start, cancel or delete
        if (mutationInProgress.current) return;

        // Fetch actual experiments from Akka
        const data = await listBenchmarks();

        // Ignore stale responses
        if (
          disposed ||
          currentRevision !== revision.current
        ) {
          return;
        }

        setExperiments(data);

        // Select active or latest experiment
        // when no valid selection exists
        setSelectedId((previous) => {

          if (
            previous &&
            data.some((item) => item.id === previous)
          ) {
            return previous;
          }

          const active = data.find(
            (item) =>
              item.status === "running" ||
              item.status === "pending"
          );

          if (active) return active.id;

          const latest = [...data].sort(
            (a, b) =>
              new Date(b.createdAt).getTime() -
              new Date(a.createdAt).getTime()
          )[0];

          return latest?.id ?? null;
        });

      } catch (err) {

        if (
          !disposed &&
          currentRevision === revision.current
        ) {
          setError(
            err instanceof Error
              ? err.message
              : "Failed to retrieve benchmark experiments."
          );
        }

      } finally {

        if (!disposed) {

          setIsLoading(false);

          // Schedule next poll after current request finishes
          timer = setTimeout(
            refreshExperiments,
            2000
          );
        }
      }
    };

    // Load experiments immediately
    void refreshExperiments();

    // Clean up when leaving the page
    return () => {

      disposed = true;

      clearTimeout(timer);
    };

  }, []);

  // Count completed experiments
  const completedExperiments = experiments.filter(
    (experiment) =>
      experiment.status === "completed"
  ).length;

  // Count successful measured inference requests
  const successfulRuns = experiments.reduce(
    (total, experiment) =>
      total +
      experiment.runs.filter(
        (run) =>
          !run.isWarmup &&
          run.status === "completed"
      ).length,
    0
  );

  // Start a benchmark through Akka
  const handleStart = async (
    config: BenchmarkConfig
  ) => {

    if (
      isRunning ||
      isLoading ||
      mutationInProgress.current
    ) return;

    mutationInProgress.current = true;
    revision.current += 1;

    setError(null);
    setIsStarting(true);

    try {

      // Send configuration to backend
      const experiment =
        await startBenchmark(config);

      // Add experiment to local dashboard state
      setExperiments((previous) => [
        experiment,
        ...previous.filter(
          (item) => item.id !== experiment.id
        ),
      ]);

      // Automatically select new experiment
      setSelectedId(experiment.id);

    } catch (err) {

      setError(
        err instanceof Error
          ? err.message
          : "Failed to start benchmark."
      );

    } finally {

      setIsStarting(false);
      mutationInProgress.current = false;
    }
  };

  // Request benchmark cancellation
  const handleCancel = async () => {

    if (
      !activeExperiment ||
      mutationInProgress.current
    ) return;

    mutationInProgress.current = true;
    revision.current += 1;

    setError(null);

    try {

      const reply = await cancelBenchmark(
        activeExperiment.id
      );

      if (!reply.success) {
        throw new Error(
          reply.error ?? "Cancellation failed."
        );
      }

      const updatedExperiment = reply.experiment;

      // Update experiment with backend response
      if (updatedExperiment) {

        setExperiments((previous) =>
          previous.map((item) =>
            item.id === updatedExperiment.id
              ? updatedExperiment
              : item
          )
        );
      }

      // Polling will retrieve final cancelled status
      // after the current inference request finishes

    } catch (err) {

      setError(
        err instanceof Error
          ? err.message
          : "Failed to cancel benchmark."
      );

    } finally {

      mutationInProgress.current = false;
    }
  };

  // Select experiment from history
  const handleSelect = (id: string) => {

    setSelectedId(id);
    setError(null);
  };

  // Delete experiment through backend API
  const handleDelete = async (id: string) => {

    if (mutationInProgress.current) return;

    const experiment = experiments.find(
      (item) => item.id === id
    );

    // Prevent deletion of active experiments
    if (
      !experiment ||
      experiment.status === "running" ||
      experiment.status === "pending"
    ) return;

    mutationInProgress.current = true;
    revision.current += 1;

    setError(null);

    try {

      // Delete experiment from Akka backend
      const reply = await deleteBenchmark(id);

      if (!reply.success) {
        throw new Error(
          reply.error ?? "Deletion failed."
        );
      }

      // Remove experiment from dashboard
      setExperiments((previous) =>
        previous.filter(
          (item) => item.id !== id
        )
      );

      // Clear selection if deleted
      setSelectedId((previous) =>
        previous === id ? null : previous
      );

    } catch (err) {

      setError(
        err instanceof Error
          ? err.message
          : "Failed to delete benchmark."
      );

    } finally {

      mutationInProgress.current = false;
    }
  };

  // Dashboard summary cards
  const summaryCards = [
    {
      label: "Total Experiments",
      value: experiments.length,
      icon: FlaskConical,
    },
    {
      label: "Available Quantizations",
      value: 3,
      icon: Layers,
    },
    {
      label: "Successful Measured Runs",
      value: successfulRuns,
      icon: Activity,
    },
    {
      label: "Completed Experiments",
      value: completedExperiments,
      icon: CheckCircle2,
    },
  ];

  return (
    <div className="experiments-page">

      {/* Page heading */}
      <div className="page-heading">

        <h1>Experiments</h1>

        <p>
          Benchmark language models, compare quantization
          strategies and evaluate inference performance.
        </p>

      </div>

      {/* Dashboard summary cards */}
      <div className="experiments-summary-grid">

        {summaryCards.map((card) => {

          const Icon = card.icon;

          return (
            <div
              className="experiments-summary-card"
              key={card.label}
            >

              <div className="experiments-summary-icon">
                <Icon size={22} />
              </div>

              <div className="experiments-summary-content">

                <span>{card.label}</span>

                <strong>{card.value}</strong>

              </div>

            </div>
          );
        })}

      </div>

      {/* Initial loading message */}
      {isLoading && (
        <p role="status">
          Loading benchmark experiments...
        </p>
      )}

      {/* Display dashboard errors */}
      {error && (
        <div
          className="benchmark-error"
          role="alert"
        >
          {error}
        </div>
      )}

      {/* Configuration and execution progress */}
      <div className="experiments-main-grid">

        <BenchmarkConfiguration
          onStart={handleStart}
          isRunning={isRunning || isLoading}
        />

        <BenchmarkProgress
          progress={
            activeExperiment?.progress ??
            selectedExperiment?.progress ??
            null
          }
          onCancel={handleCancel}
        />

      </div>

      {/* Display selected experiment */}
      {selectedExperiment && (
        <div className="experiments-selected">

          <span>Selected Experiment</span>

          <strong>
            {selectedExperiment.config.name}
          </strong>

        </div>
      )}

      {/* Actual benchmark comparison results */}
      <BenchmarkResults
        summaries={
          selectedExperiment?.summaries ?? []
        }
      />

      {/* Actual benchmark performance charts */}
      <BenchmarkCharts
        summaries={
          selectedExperiment?.summaries ?? []
        }
      />

      {/* Backend experiment history */}
      <BenchmarkHistory
        experiments={experiments}
        selectedId={selectedId}
        onSelect={handleSelect}
        onDelete={handleDelete}
      />

    </div>
  );
}