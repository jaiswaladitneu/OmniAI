// Import icons for experiment history
import {
  History,
  Eye,
  Trash2,
  Clock,
} from "lucide-react";

// Import benchmark data types
import type {
  BenchmarkExperiment,
} from "../../types/benchmark";

// Define component properties
interface Props {

  // List of previous benchmark experiments
  experiments: BenchmarkExperiment[];

  // Currently selected experiment
  selectedId: string | null;

  // Callback for viewing experiment results
  onSelect: (id: string) => void;

  // Callback for deleting an experiment
  onDelete: (id: string) => void;
}

// Convert timestamp into a readable date
function formatDate(timestamp: string): string {

  return new Date(timestamp).toLocaleString();
}

// Convert execution duration into minutes and seconds
function formatDuration(
  milliseconds: number | null
): string {

  // Handle unavailable execution duration
  if (milliseconds === null) {
    return "—";
  }

  // Convert milliseconds into seconds
  const totalSeconds = Math.floor(
    Math.max(0, milliseconds) / 1000
  );

  // Calculate minutes and remaining seconds
  const minutes = Math.floor(totalSeconds / 60);
  const seconds = totalSeconds % 60;

  return `${minutes}m ${seconds}s`;
}

// Define benchmark history component
export default function BenchmarkHistory({
  experiments,
  selectedId,
  onSelect,
  onDelete,
}: Props) {

  // Sort experiments from newest to oldest
  const sortedExperiments = [...experiments].sort(
    (first, second) =>
      new Date(second.createdAt).getTime() -
      new Date(first.createdAt).getTime()
  );

  // Handle experiment deletion
  const handleDelete = (
    experiment: BenchmarkExperiment
  ) => {

    // Prevent deletion of active experiments
    if (
      experiment.status === "running" ||
      experiment.status === "pending"
    ) {
      return;
    }

    // Ask for confirmation before deletion
    const confirmed = window.confirm(
      `Delete "${experiment.config.name}"?`
    );

    // Delete only after user confirmation
    if (confirmed) {
      onDelete(experiment.id);
    }
  };

  // Render benchmark history
  return (
    <section className="benchmark-panel">

      {/* Panel heading */}
      <div className="benchmark-panel-heading">

        <History size={20} />

        <h3>Experiment History</h3>

        <span className="benchmark-history-count">
          {experiments.length}
        </span>

      </div>

      {/* Display empty state */}
      {sortedExperiments.length === 0 ? (

        <div className="benchmark-empty-state">

          <History size={32} />

          <h4>No Previous Experiments</h4>

          <p>
            Run your first benchmark to start building
            your experiment history.
          </p>

        </div>

      ) : (

        <div className="benchmark-table-wrapper">

          <table className="benchmark-history-table">

            {/* Table headings */}
            <thead>
              <tr>
                <th scope="col">Experiment</th>
                <th scope="col">Models</th>
                <th scope="col">Runs</th>
                <th scope="col">Status</th>
                <th scope="col">Duration</th>
                <th scope="col">Created At</th>
                <th scope="col">Actions</th>
              </tr>
            </thead>

            {/* Experiment history records */}
            <tbody>

              {sortedExperiments.map((experiment) => {

                // Check whether experiment is selected
                const isSelected =
                  selectedId === experiment.id;

                // Check whether experiment is active
                const isActive =
                  experiment.status === "running" ||
                  experiment.status === "pending";

                // Count planned measured inference runs
                const measuredRuns =
                  experiment.config.quantizations.length *
                  experiment.config.prompts.length *
                  experiment.config.repetitions;

                // Format experiment status
                const statusLabel =
                  experiment.status.charAt(0).toUpperCase() +
                  experiment.status.slice(1);

                return (
                  <tr
                    key={experiment.id}
                    className={
                      isSelected ? "selected" : ""
                    }
                  >

                    {/* Experiment name */}
                    <td>

                      <div className="benchmark-history-name">

                        <strong>
                          {experiment.config.name}
                        </strong>

                        <small>
                          {experiment.config.prompts.length}
                          {" "}prompts
                        </small>

                      </div>

                    </td>

                    {/* Selected quantization levels */}
                    <td>

                      <div className="benchmark-history-models">

                        {experiment.config.quantizations.map(
                          (quantization) => (

                            <span
                              key={quantization}
                              className={
                                `benchmark-model-tag ${quantization.toLowerCase()}`
                              }
                            >
                              {quantization}
                            </span>

                          )
                        )}

                      </div>

                    </td>

                    {/* Number of planned measured runs */}
                    <td>{measuredRuns}</td>

                    {/* Experiment status */}
                    <td>

                      <span
                        className={
                          `benchmark-history-status ${experiment.status}`
                        }
                      >
                        {statusLabel}
                      </span>

                    </td>

                    {/* Total execution duration */}
                    <td>

                      <div className="benchmark-history-duration">

                        <Clock size={14} />

                        {formatDuration(
                          experiment.durationMs
                        )}

                      </div>

                    </td>

                    {/* Experiment creation timestamp */}
                    <td>

                      {formatDate(
                        experiment.createdAt
                      )}

                    </td>

                    {/* Experiment actions */}
                    <td>

                      <div className="benchmark-history-actions">

                        {/* View experiment results */}
                        <button
                          type="button"
                          className="benchmark-view-button"
                          title="View experiment"
                          aria-label={
                            `View ${experiment.config.name}`
                          }
                          onClick={() =>
                            onSelect(experiment.id)
                          }
                        >
                          <Eye size={16} />
                        </button>

                        {/* Delete experiment */}
                        <button
                          type="button"
                          className="benchmark-delete-button"
                          title="Delete experiment"
                          aria-label={
                            `Delete ${experiment.config.name}`
                          }
                          disabled={isActive}
                          onClick={() =>
                            handleDelete(experiment)
                          }
                        >
                          <Trash2 size={16} />
                        </button>

                      </div>

                    </td>

                  </tr>
                );
              })}

            </tbody>

          </table>

        </div>

      )}

      {/* Explain experiment history functionality */}
      <div className="benchmark-info">

        Select an experiment to review its performance
        metrics and comparison charts. Active experiments
        cannot be deleted.

      </div>

    </section>
  );
}