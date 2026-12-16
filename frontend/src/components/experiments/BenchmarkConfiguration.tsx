// Import React state management
import { useEffect, useState } from "react";

// Import icons
import { FlaskConical, Play, Plus, RotateCcw, Trash2 } from "lucide-react";

// Import benchmark configuration type
import type { BenchmarkConfig } from "../../types/benchmark";

// Import supported quantization levels
import type { Quantization } from "../../types/playground";

// Define component properties
interface Props {
  onStart: (config: BenchmarkConfig) => void;
  isRunning: boolean;
}

// Define available quantization levels
const availableQuantizations: Quantization[] = [
  "FP16",
  "INT8",
  "INT4",
];

// Define initial benchmark configuration
const initialConfig: BenchmarkConfig = {
  name: "Qwen 2.5 Quantization Benchmark",

  quantizations: ["FP16", "INT8", "INT4"],

  prompts: [
    "Explain retrieval-augmented generation in three sentences.",
    "Explain the difference between supervised and unsupervised learning.",
    "Write a Python function to calculate factorial.",
  ],

  repetitions: 3,
  warmupRuns: 1,
  temperature: 0,
  maxTokens: 256,
};

// Versioned browser storage key for benchmark preferences
const STORAGE_KEY = "omniai.benchmark.config.v1";

// Restore saved configuration, falling back safely to defaults.
// Empty names, blank prompts and empty model selections are valid drafts.
function loadConfig(): BenchmarkConfig {
  try {
    const saved = window.localStorage.getItem(STORAGE_KEY);
    if (!saved) return initialConfig;

    const value = JSON.parse(saved) as Partial<BenchmarkConfig> | null;
    if (!value || typeof value !== "object") return initialConfig;

    return {
      name: typeof value.name === "string" ? value.name : initialConfig.name,
      quantizations:
        Array.isArray(value.quantizations) &&
        value.quantizations.every((item) => availableQuantizations.includes(item)) &&
        new Set(value.quantizations).size === value.quantizations.length
          ? value.quantizations
          : initialConfig.quantizations,
      prompts:
        Array.isArray(value.prompts) &&
        value.prompts.length >= 1 && value.prompts.length <= 10 &&
        value.prompts.every((item) => typeof item === "string")
          ? value.prompts
          : initialConfig.prompts,
      // Preserve finite numeric drafts; handleStart still validates their ranges.
      repetitions: typeof value.repetitions === "number" && Number.isFinite(value.repetitions)
        ? value.repetitions : initialConfig.repetitions,
      warmupRuns: typeof value.warmupRuns === "number" && Number.isFinite(value.warmupRuns)
        ? value.warmupRuns : initialConfig.warmupRuns,
      temperature: typeof value.temperature === "number" && Number.isFinite(value.temperature) &&
        value.temperature >= 0 && value.temperature <= 1
        ? value.temperature : initialConfig.temperature,
      maxTokens: typeof value.maxTokens === "number" &&
        [64, 128, 256, 512, 1024, 2048, 4096].includes(value.maxTokens)
        ? value.maxTokens : initialConfig.maxTokens,
    };
  } catch {
    return initialConfig;
  }
}

// Define the benchmark configuration component
export default function BenchmarkConfiguration({
  onStart,
  isRunning,
}: Props) {

  // Store benchmark configuration
  const [config, setConfig] =
    useState<BenchmarkConfig>(loadConfig);

  // Store validation errors
  const [error, setError] =
    useState<string | null>(null);

  // Save the current draft whenever configuration changes.
  useEffect(() => {
    try {
      window.localStorage.setItem(STORAGE_KEY, JSON.stringify(config));
    } catch {
      // Storage may be blocked or full; keep the form usable.
    }
  }, [config]);

  // Restore defaults; the effect also persists the reset configuration.
  const resetConfig = () => {
    if (isRunning) return;
    setConfig(initialConfig);
    setError(null);
  };

  // Update an individual configuration property
  const updateConfig = <K extends keyof BenchmarkConfig,>(
    key: K,
    value: BenchmarkConfig[K]
  ) => {

    setConfig((previous) => ({
      ...previous,
      [key]: value,
    }));

    setError(null);
  };

  // Select or deselect a quantization level
  const toggleQuantization = (
    quantization: Quantization
  ) => {

    setConfig((previous) => {

      // Check whether the model is already selected
      const selected =
        previous.quantizations.includes(quantization);

      return {
        ...previous,

        // Remove selected models or append new models
        quantizations: selected
          ? previous.quantizations.filter(
              (item) => item !== quantization
            )
          : [...previous.quantizations, quantization],
      };
    });

    setError(null);
  };

  // Add a new empty prompt
  const addPrompt = () => {

    updateConfig("prompts", [
      ...config.prompts,
      "",
    ]);
  };

  // Update an existing prompt
  const updatePrompt = (
    index: number,
    value: string
  ) => {

    updateConfig(
      "prompts",
      config.prompts.map((prompt, promptIndex) =>
        promptIndex === index ? value : prompt
      )
    );
  };

  // Remove a prompt
  const removePrompt = (index: number) => {

    updateConfig(
      "prompts",
      config.prompts.filter(
        (_, promptIndex) => promptIndex !== index
      )
    );
  };

  // Count non-empty prompts
  const validPromptCount = config.prompts.filter(
    (prompt) => prompt.trim().length > 0
  ).length;

  // Calculate measured inference requests
  const measuredRuns =
    config.quantizations.length *
    validPromptCount *
    config.repetitions;

  // Calculate warm-up inference requests
  const warmupRuns =
    config.quantizations.length *
    config.warmupRuns;

  // Calculate total inference requests
  const totalRuns = measuredRuns + warmupRuns;

  // Validate configuration and start benchmark
  const handleStart = () => {

    // Prevent simultaneous experiments
    if (isRunning) return;

    // Validate experiment name
    if (!config.name.trim()) {
      setError("Please enter an experiment name.");
      return;
    }

    // Validate model selection
    if (config.quantizations.length === 0) {
      setError("Select at least one quantization level.");
      return;
    }

    // Remove empty prompts
    const cleanedPrompts = config.prompts
      .map((prompt) => prompt.trim())
      .filter(Boolean);

    // Validate prompt selection
    if (cleanedPrompts.length === 0) {
      setError("Enter at least one benchmark prompt.");
      return;
    }

    // Validate measured repetitions
    if (
      !Number.isInteger(config.repetitions) ||
      config.repetitions < 1 ||
      config.repetitions > 10
    ) {
      setError("Repetitions must be between 1 and 10.");
      return;
    }

    // Validate warm-up runs
    if (
      !Number.isInteger(config.warmupRuns) ||
      config.warmupRuns < 0 ||
      config.warmupRuns > 5
    ) {
      setError("Warm-up runs must be between 0 and 5.");
      return;
    }

    // Validate temperature
    if (
      !Number.isFinite(config.temperature) ||
      config.temperature < 0 ||
      config.temperature > 1
    ) {
      setError("Temperature must be between 0 and 1.");
      return;
    }

    // Validate maximum output tokens
    if (
      !Number.isInteger(config.maxTokens) ||
      config.maxTokens < 64 ||
      config.maxTokens > 4096
    ) {
      setError("Maximum tokens must be between 64 and 4096.");
      return;
    }

    // Clear previous validation errors
    setError(null);

    // Send validated configuration to parent component
    onStart({
      ...config,
      name: config.name.trim(),
      prompts: cleanedPrompts,
    });
  };

  // Render benchmark configuration interface
  return (
    <section className="benchmark-panel">

      {/* Component heading */}
      <div className="benchmark-panel-heading">
        <FlaskConical size={20} />
        <h3>Benchmark Configuration</h3>
      </div>

      {/* Experiment name */}
      <div className="benchmark-field">

        <label htmlFor="benchmark-name">
          Experiment Name
        </label>

        <input
          id="benchmark-name"
          type="text"
          value={config.name}
          disabled={isRunning}
          onChange={(event) =>
            updateConfig("name", event.target.value)
          }
        />

      </div>

      {/* Quantization selection */}
      <div className="benchmark-field">

        <label>Quantization Levels</label>

        <div className="benchmark-quantizations">

          {availableQuantizations.map((quantization) => (

            <button
              key={quantization}
              type="button"
              disabled={isRunning}
              aria-pressed={
                config.quantizations.includes(quantization)
              }
              className={`benchmark-quantization ${
                config.quantizations.includes(quantization)
                  ? "selected"
                  : ""
              }`}
              onClick={() =>
                toggleQuantization(quantization)
              }
            >
              {quantization}
            </button>

          ))}

        </div>

      </div>

      {/* Benchmark prompts */}
      <div className="benchmark-field">

        <div className="benchmark-field-heading">

          <label>Benchmark Prompts</label>

          <button
            type="button"
            className="benchmark-add-button"
            disabled={
              isRunning || config.prompts.length >= 10
            }
            onClick={addPrompt}
          >
            <Plus size={16} />
            Add Prompt
          </button>

        </div>

        {config.prompts.map((prompt, index) => (

          <div
            className="benchmark-prompt-row"
            key={index}
          >

            <textarea
              aria-label={`Benchmark prompt ${index + 1}`}
              value={prompt}
              rows={3}
              disabled={isRunning}
              placeholder={`Enter prompt ${index + 1}`}
              onChange={(event) =>
                updatePrompt(index, event.target.value)
              }
            />

            <button
              type="button"
              className="benchmark-remove-button"
              aria-label={`Remove prompt ${index + 1}`}
              disabled={
                isRunning || config.prompts.length === 1
              }
              onClick={() => removePrompt(index)}
            >
              <Trash2 size={16} />
            </button>

          </div>

        ))}

      </div>

      {/* Repetitions and warm-up configuration */}
      <div className="benchmark-config-grid">

        <div className="benchmark-field">

          <label htmlFor="benchmark-repetitions">
            Repetitions per Prompt
          </label>

          <input
            id="benchmark-repetitions"
            type="number"
            min={1}
            max={10}
            value={config.repetitions}
            disabled={isRunning}
            onChange={(event) =>
              updateConfig(
                "repetitions",
                Number(event.target.value)
              )
            }
          />

        </div>

        <div className="benchmark-field">

          <label htmlFor="benchmark-warmup">
            Warm-up Runs per Model
          </label>

          <input
            id="benchmark-warmup"
            type="number"
            min={0}
            max={5}
            value={config.warmupRuns}
            disabled={isRunning}
            onChange={(event) =>
              updateConfig(
                "warmupRuns",
                Number(event.target.value)
              )
            }
          />

        </div>

      </div>

      {/* Temperature configuration */}
      <div className="benchmark-field">

        <label htmlFor="benchmark-temperature">
          Temperature: {config.temperature.toFixed(1)}
        </label>

        <input
          id="benchmark-temperature"
          type="range"
          min={0}
          max={1}
          step={0.1}
          value={config.temperature}
          disabled={isRunning}
          onChange={(event) =>
            updateConfig(
              "temperature",
              Number(event.target.value)
            )
          }
        />

      </div>

      {/* Maximum output tokens */}
      <div className="benchmark-field">

        <label htmlFor="benchmark-tokens">
          Maximum Output Tokens
        </label>

        <select
          id="benchmark-tokens"
          value={config.maxTokens}
          disabled={isRunning}
          onChange={(event) =>
            updateConfig(
              "maxTokens",
              Number(event.target.value)
            )
          }
        >
          <option value={64}>64</option>
          <option value={128}>128</option>
          <option value={256}>256</option>
          <option value={512}>512</option>
          <option value={1024}>1024</option>
          <option value={2048}>2048</option>
          <option value={4096}>4096</option>
        </select>

      </div>

      {/* Estimated benchmark workload */}
      <div className="benchmark-run-summary">

        <div>
          <span>Measured Runs</span>
          <strong>{measuredRuns}</strong>
        </div>

        <div>
          <span>Warm-up Runs</span>
          <strong>{warmupRuns}</strong>
        </div>

        <div>
          <span>Total Requests</span>
          <strong>{totalRuns}</strong>
        </div>

      </div>

      {/* Validation error */}
      {error && (
        <div className="benchmark-error" role="alert">
          {error}
        </div>
      )}

      {/* Reset saved configuration using the existing secondary button style */}
      <button
        type="button"
        className="benchmark-add-button"
        disabled={isRunning}
        onClick={resetConfig}
      >
        <RotateCcw size={16} />
        Reset to Defaults
      </button>

      {/* Start benchmark button */}
      <button
        type="button"
        className="benchmark-start-button"
        disabled={isRunning}
        onClick={handleStart}
      >
        <Play size={18} />

        {isRunning
          ? "Benchmark Running..."
          : "Start Benchmark"}

      </button>

    </section>
  );
}