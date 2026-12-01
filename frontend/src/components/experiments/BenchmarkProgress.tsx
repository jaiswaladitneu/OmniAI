// Import icons for benchmark execution status
import {
  Activity,
  Clock,
  LoaderCircle,
  CheckCircle2,
  XCircle,
  Square,
} from "lucide-react";

// Import benchmark progress data type
import type {
  BenchmarkProgress as BenchmarkProgressData,
} from "../../types/benchmark";

// Define component properties
interface Props {
  progress: BenchmarkProgressData | null;
  onCancel: () => void;
}

// Convert milliseconds into a readable duration
function formatDuration(milliseconds: number): string {

  // Convert milliseconds into total seconds
  const totalSeconds = Math.floor(
    Math.max(0, milliseconds) / 1000
  );

  // Calculate minutes
  const minutes = Math.floor(totalSeconds / 60);

  // Calculate remaining seconds
  const seconds = totalSeconds % 60;

  // Display duration
  return `${minutes}m ${seconds}s`;
}

// Define benchmark progress component
export default function BenchmarkProgress({
  progress,
  onCancel,
}: Props) {

  // Display an empty state before benchmark execution
  if (!progress) {
    return (
      <section className="benchmark-panel">

        <div className="benchmark-panel-heading">
          <Activity size={20} />
          <h3>Benchmark Progress</h3>
        </div>

        <div className="benchmark-empty-state">
          <Activity size={32} />

          <h4>No Active Benchmark</h4>

          <p>
            Configure and start an experiment to monitor
            model performance in real time.
          </p>
        </div>

      </section>
    );
  }

  // Check whether the experiment is active
  const isRunning =
    progress.status === "running" ||
    progress.status === "pending";

  // Check whether the experiment completed
  const isCompleted =
    progress.status === "completed";

  // Check whether the experiment failed
  const isFailed =
    progress.status === "failed";

  // Check whether the experiment was cancelled
  const isCancelled =
    progress.status === "cancelled";

  // Keep progress percentage between zero and 100
  const percentage = Math.min(
    100,
    Math.max(0, progress.percentage)
  );

  // Calculate remaining inference requests
  const remainingRuns = Math.max(
    0,
    progress.totalRuns - progress.completedRuns
  );

  // Estimate remaining execution time
  const estimatedRemainingMs =
    progress.completedRuns > 0 && isRunning
      ? (
          progress.elapsedMs /
          progress.completedRuns
        ) * remainingRuns
      : null;

  // Convert execution status into readable text
  const statusLabel =
    progress.status.charAt(0).toUpperCase() +
    progress.status.slice(1);

  // Render benchmark execution progress
  return (
    <section className="benchmark-panel">

      {/* Panel heading */}
      <div className="benchmark-panel-heading">
        <Activity size={20} />
        <h3>Benchmark Progress</h3>
      </div>

      {/* Current benchmark status */}
      <div
        className={`benchmark-status ${progress.status}`}
      >

        {isRunning && (
          <LoaderCircle
            size={18}
            className="benchmark-spinner"
          />
        )}

        {isCompleted && (
          <CheckCircle2 size={18} />
        )}

        {isFailed && (
          <XCircle size={18} />
        )}

        {isCancelled && (
          <Square size={18} />
        )}

        <span>{statusLabel}</span>

      </div>

      {/* Progress percentage */}
      <div className="benchmark-progress-heading">

        <span>Overall Progress</span>

        <strong>
          {percentage.toFixed(1)}%
        </strong>

      </div>

      {/* Progress bar */}
      <div
        className="benchmark-progress-track"
        role="progressbar"
        aria-label="Benchmark execution progress"
        aria-valuemin={0}
        aria-valuemax={100}
        aria-valuenow={percentage}
      >

        <div
          className={`benchmark-progress-fill ${progress.status}`}
          style={{
            width: `${percentage}%`,
          }}
        />

      </div>

      {/* Completed request count */}
      <div className="benchmark-progress-caption">

        {progress.completedRuns} of{" "}
        {progress.totalRuns} requests finished

      </div>

      {/* Execution statistics */}
      <div className="benchmark-progress-grid">

        <div className="benchmark-progress-stat">

          <span>Completed Runs</span>

          <strong>
            {progress.completedRuns}
          </strong>

        </div>

        <div className="benchmark-progress-stat">

          <span>Remaining Runs</span>

          <strong>
            {remainingRuns}
          </strong>

        </div>

        <div className="benchmark-progress-stat">

          <span>Elapsed Time</span>

          <strong>
            {formatDuration(progress.elapsedMs)}
          </strong>

        </div>

        <div className="benchmark-progress-stat">

          <span>Estimated Remaining</span>

          <strong>
            {estimatedRemainingMs === null
              ? "—"
              : formatDuration(estimatedRemainingMs)}
          </strong>

        </div>

      </div>

      {/* Display current inference details */}
      {isRunning && (
        <div className="benchmark-current-run">

          <h4>Current Execution</h4>

          <div className="benchmark-detail-row">

            <span>Quantization</span>

            <strong>
              {progress.currentQuantization ?? "—"}
            </strong>

          </div>

          <div className="benchmark-detail-row">

            <span>Execution Phase</span>

            <strong>
              {progress.phase === "warmup"
                ? "Warm-up"
                : progress.phase === "measurement"
                  ? "Measurement"
                  : "—"}
            </strong>

          </div>

          {/* Display currently executing prompt */}
          {progress.currentPrompt && (
            <div className="benchmark-current-prompt">

              <span>Current Prompt</span>

              <p>{progress.currentPrompt}</p>

            </div>
          )}

        </div>
      )}

      {/* Explain warm-up execution */}
      {isRunning && progress.phase === "warmup" && (
        <div className="benchmark-info">

          <Clock size={16} />

          <span>
            Warming up the model. These runs are
            excluded from measured performance statistics.
          </span>

        </div>
      )}

      {/* Display experiment completion */}
      {isCompleted && (
        <div className="benchmark-success">

          <CheckCircle2 size={18} />

          <span>
            Benchmark execution completed.
            Review the results for individual run failures.
          </span>

        </div>
      )}

      {/* Display experiment failure */}
      {isFailed && (
        <div className="benchmark-error">
          Benchmark execution failed.
        </div>
      )}

      {/* Display experiment cancellation */}
      {isCancelled && (
        <div className="benchmark-info">
          Benchmark execution was cancelled.
        </div>
      )}

      {/* Allow cancellation during execution */}
      {isRunning && (
        <button
          type="button"
          className="benchmark-cancel-button"
          onClick={onCancel}
        >
          <Square size={16} />

          Cancel Benchmark

        </button>
      )}

    </section>
  );
}