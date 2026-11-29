import { SlidersHorizontal } from "lucide-react";

import type {
  ModelConfig,
  RetrievalMode,
} from "../../types/playground";

interface Props {
  config: ModelConfig;
  onChange: (config: ModelConfig) => void;
}

export default function ConfigurationPanel({
  config,
  onChange,
}: Props) {
  return (
    <section className="playground-panel">
      <div className="panel-heading">
        <SlidersHorizontal size={18} />
        <h3>Configuration</h3>
      </div>

      <div className="config-field">
        <label htmlFor="retrieval">
          Retrieval Strategy
        </label>

        <select
          id="retrieval"
          value={config.retrieval}
          onChange={(e) =>
            onChange({
              ...config,
              retrieval: e.target.value as RetrievalMode,
            })
          }
        >
          <option value="none">No Retrieval</option>
          <option value="vector">Vector Search</option>
          <option value="bm25">BM25</option>
          <option value="hybrid">Hybrid Search</option>
          <option value="rerank">Hybrid + Rerank</option>
        </select>
      </div>

      <div className="config-field">
        <div className="field-label">
          <label htmlFor="temperature">
            Temperature
          </label>

          <span>{config.temperature.toFixed(1)}</span>
        </div>

        <input
          id="temperature"
          type="range"
          min="0"
          max="1"
          step="0.1"
          value={config.temperature}
          onChange={(e) =>
            onChange({
              ...config,
              temperature: Number(e.target.value),
            })
          }
        />

        <small>
          Lower values produce more predictable responses.
        </small>
      </div>

      <div className="config-field">
        <label htmlFor="maxTokens">
          Maximum Output Tokens
        </label>

        <select
          id="maxTokens"
          value={config.maxTokens}
          onChange={(e) =>
            onChange({
              ...config,
              maxTokens: Number(e.target.value),
            })
          }
        >
          {[256, 512, 1024, 2048, 4096].map(
            (value) => (
              <option key={value} value={value}>
                {value}
              </option>
            )
          )}
        </select>
      </div>
    </section>
  );
}