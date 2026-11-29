import { Layers } from "lucide-react";

import type {
  ModelConfig,
  Quantization,
} from "../../types/playground";

interface Props {
  config: ModelConfig;
  onChange: (config: ModelConfig) => void;
}

const precisions: Quantization[] = [
  "FP16",
  "INT8",
  "INT4",
];

export default function ModelSelector({
  config,
  onChange,
}: Props) {
  return (
    <div className="model-selector">
      <div className="model-field">
        <label htmlFor="model">Language Model</label>

        <div className="model-input">
          <Layers size={18} />

          <select
            id="model"
            value={config.model}
            onChange={(e) =>
              onChange({
                ...config,
                model: e.target.value,
              })
            }
          >
            <option value="qwen2.5:1.5b">
              Qwen 2.5 — 1.5B
            </option>
          </select>
        </div>
      </div>

      <div className="model-field">
        <label>Quantization</label>

        <div className="precision-options">
          {precisions.map((precision) => (
            <button
              key={precision}
              aria-pressed={
                config.quantization === precision
              }
              className={
                config.quantization === precision
                  ? "precision-button selected"
                  : "precision-button"
              }
              onClick={() =>
                onChange({
                  ...config,
                  quantization: precision,
                })
              }
            >
              {precision}
            </button>
          ))}
        </div>
      </div>
    </div>
  );
}