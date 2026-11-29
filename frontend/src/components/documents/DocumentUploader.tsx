import { useState, useRef } from "react";
import type { DragEvent } from "react";

import {
  CloudUpload,
  FileText,
  AlertCircle,
  X,
} from "lucide-react";

interface Props {
  onFilesSelected: (files: File[]) => void;
  existingFiles?: string[];
}

const ALLOWED_EXTENSIONS = [
  "pdf",
  "txt",
  "csv",
  "docx",
  "xlsx",
];

const MAX_FILE_SIZE = 50 * 1024 * 1024;

export default function DocumentUploader({
  onFilesSelected,
  existingFiles = [],
}: Props) {
  const [isDragging, setIsDragging] = useState(false);
  const [errors, setErrors] = useState<string[]>([]);

  const inputRef = useRef<HTMLInputElement>(null);

  const validateFiles = (files: File[]) => {
    const validFiles: File[] = [];
    const validationErrors: string[] = [];

    const knownFiles = new Set(existingFiles);

    files.forEach((file) => {
      const extension = file.name
        .split(".")
        .pop()
        ?.toLowerCase();

      if (
        !extension ||
        !ALLOWED_EXTENSIONS.includes(extension)
      ) {
        validationErrors.push(
          `${file.name}: Unsupported file format.`
        );
        return;
      }

      if (file.size > MAX_FILE_SIZE) {
        validationErrors.push(
          `${file.name}: File exceeds the 50 MB limit.`
        );
        return;
      }

      if (file.size === 0) {
        validationErrors.push(
          `${file.name}: File is empty.`
        );
        return;
      }

      if (knownFiles.has(file.name)) {
        validationErrors.push(
          `${file.name}: Document already exists.`
        );
        return;
      }

      knownFiles.add(file.name);
      validFiles.push(file);
    });

    setErrors(validationErrors);

    if (validFiles.length > 0) {
      onFilesSelected(validFiles);
    }
  };

  const handleDrop = (
    event: DragEvent<HTMLDivElement>
  ) => {
    event.preventDefault();
    setIsDragging(false);

    validateFiles(
      Array.from(event.dataTransfer.files)
    );
  };

  return (
    <section className="document-uploader">
      <div
        className={`upload-zone ${
          isDragging ? "dragging" : ""
        }`}
        onDragOver={(event) => {
          event.preventDefault();
          setIsDragging(true);
        }}
        onDragLeave={(event) => {
          if (
            !event.currentTarget.contains(
              event.relatedTarget as Node | null
            )
          ) {
            setIsDragging(false);
          }
        }}
        onDrop={handleDrop}
      >
        <div className="upload-icon">
          <CloudUpload size={36} />
        </div>

        <h3>Drag and drop your documents</h3>

        <p>
          Upload documents to build your enterprise
          knowledge base.
        </p>

        <input
          ref={inputRef}
          type="file"
          multiple
          hidden
          accept=".pdf,.txt,.csv,.docx,.xlsx"
          onChange={(event) => {
            validateFiles(
              Array.from(event.target.files ?? [])
            );

            event.target.value = "";
          }}
        />

        <button
          className="upload-button"
          onClick={() => inputRef.current?.click()}
        >
          <FileText size={17} />
          Browse Files
        </button>

        <span className="upload-formats">
          PDF, TXT, CSV, DOCX, XLSX
          · Maximum 50 MB per file
        </span>
      </div>

      {errors.length > 0 && (
        <div className="upload-errors">
          <div className="upload-error-heading">
            <AlertCircle size={18} />
            <strong>File validation errors</strong>

            <button
              aria-label="Dismiss errors"
              onClick={() => setErrors([])}
            >
              <X size={16} />
            </button>
          </div>

          {errors.map((error, index) => (
            <p key={index}>{error}</p>
          ))}
        </div>
      )}
    </section>
  );
}