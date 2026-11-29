import { useRef, useState } from "react";
import type { DragEvent } from "react";

import {
  FileSpreadsheet,
  Upload,
  Loader2,
  AlertCircle,
} from "lucide-react";

import { loadDataset } from "../../services/datasetService";
import type { Dataset } from "../../types/dataset";

interface Props {
  onDatasetLoaded: (dataset: Dataset) => void;
}

export default function DatasetUploader({
  onDatasetLoaded,
}: Props) {
  const inputRef = useRef<HTMLInputElement>(null);

  const [loading, setLoading] = useState(false);
  const [dragging, setDragging] = useState(false);
  const [error, setError] = useState("");

  const handleFile = async (file?: File) => {
    if (!file || loading) return;

    setLoading(true);
    setError("");

    try {
      const dataset = await loadDataset(file);
      onDatasetLoaded(dataset);
    } catch (err) {
      setError(
        err instanceof Error
          ? err.message
          : "Unable to process dataset."
      );
    } finally {
      setLoading(false);
    }
  };

  const handleDrop = (
    event: DragEvent<HTMLDivElement>
  ) => {
    event.preventDefault();
    setDragging(false);

    void handleFile(event.dataTransfer.files[0]);
  };

  return (
    <section className="dataset-uploader">
      <div
        className={`dataset-upload-zone ${
          dragging ? "dragging" : ""
        }`}
        onDragOver={(event) => {
          event.preventDefault();
          setDragging(true);
        }}
        onDragLeave={() => setDragging(false)}
        onDrop={handleDrop}
      >
        <div className="dataset-upload-icon">
          {loading ? (
            <Loader2
              size={36}
              className="dataset-spinner"
            />
          ) : (
            <FileSpreadsheet size={36} />
          )}
        </div>

        <h3>
          {loading
            ? "Processing your dataset..."
            : "Upload your dataset"}
        </h3>

        <p>
          Explore, visualize and analyze your
          structured business data.
        </p>

        <input
          ref={inputRef}
          type="file"
          accept=".csv,.xlsx"
          hidden
          disabled={loading}
          onChange={(event) => {
            void handleFile(event.target.files?.[0]);
            event.target.value = "";
          }}
        />

        <button
          className="dataset-upload-button"
          disabled={loading}
          onClick={() => inputRef.current?.click()}
        >
          <Upload size={17} />

          {loading
            ? "Processing..."
            : "Browse Dataset"}
        </button>

        <span className="dataset-upload-formats">
          CSV, XLSX · Maximum 20 MB
        </span>
      </div>

      {error && (
        <div className="dataset-error" role="alert">
          <AlertCircle size={18} />
          <span>{error}</span>
        </div>
      )}
    </section>
  );
}