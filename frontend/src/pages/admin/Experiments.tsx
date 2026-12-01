// Import React state management
import { useState } from "react";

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

// Import experiment dashboard styles
import "../../styles/experiments.css";

// Define the experiments dashboard
export default function Experiments() {

  // Store benchmark experiments
  const [experiments, setExperiments] =
    useState<BenchmarkExperiment[]>([]);

  // Store the currently selected experiment ID
  const [selectedId, setSelectedId] =
    useState<string | null>(null);

  // Store dashboard error messages
  const [error, setError] =
    useState<string | null>(null);

  // Find the currently selected experiment
  const selectedExperiment =
    experiments.find(
      (experiment) => experiment.id === selectedId
    ) ?? null;

  // Find the currently active experiment
  const activeExperiment =
    experiments.find(
      (experiment) =>
        experiment.status === "running" ||
        experiment.status === "pending"
    ) ?? null;

  // Determine whether a benchmark is running
  const isRunning = activeExperiment !== null;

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

  // Handle benchmark execution
  const handleStart = (
    config: BenchmarkConfig
  ) => {

    // Prevent simultaneous benchmark execution
    if (isRunning) return;

    // Clear previous errors
    setError(null);

    // Log the validated configuration during development
    console.info(
      "Benchmark configuration:",
      config
    );

    // Backend execution will be connected later
    setError(
      "Benchmark execution is not connected yet. " +
      "The configuration is valid."
    );
  };

  // Handle benchmark cancellation
  const handleCancel = () => {

    // Check whether an active experiment exists
    if (!activeExperiment) return;

    // Backend cancellation will be connected later
    setError(
      "Backend cancellation is not connected yet."
    );
  };

  // Select an experiment from history
  const handleSelect = (id: string) => {

    // Update the selected experiment
    setSelectedId(id);

    // Clear previous errors
    setError(null);
  };

  // Delete an experiment from local state
  const handleDelete = (id: string) => {

    // Find the requested experiment
    const experiment = experiments.find(
      (item) => item.id === id
    );

    // Prevent deletion of active experiments
    if (
      !experiment ||
      experiment.status === "running" ||
      experiment.status === "pending"
    ) {
      return;
    }

    // Remove the selected experiment
    setExperiments((previous) =>
      previous.filter(
        (item) => item.id !== id
      )
    );

    // Clear selection if the selected experiment was deleted
    setSelectedId((previous) =>
      previous === id ? null : previous
    );
  };

  // Define dashboard summary cards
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

  // Render the experiments dashboard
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

          // Retrieve the icon component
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

        {/* Benchmark configuration */}
        <BenchmarkConfiguration
          onStart={handleStart}
          isRunning={isRunning}
        />

        {/* Active benchmark progress */}
        <BenchmarkProgress
          progress={
            activeExperiment?.progress ??
            selectedExperiment?.progress ??
            null
          }
          onCancel={handleCancel}
        />

      </div>

      {/* Display selected experiment information */}
      {selectedExperiment && (
        <div className="experiments-selected">

          <span>Selected Experiment</span>

          <strong>
            {selectedExperiment.config.name}
          </strong>

        </div>
      )}

      {/* Benchmark comparison table */}
      <BenchmarkResults
        summaries={
          selectedExperiment?.summaries ?? []
        }
      />

      {/* Benchmark performance charts */}
      <BenchmarkCharts
        summaries={
          selectedExperiment?.summaries ?? []
        }
      />

      {/* Previous experiment records */}
      <BenchmarkHistory
        experiments={experiments}
        selectedId={selectedId}
        onSelect={handleSelect}
        onDelete={handleDelete}
      />

    </div>
  );
}