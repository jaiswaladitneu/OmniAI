import { useState } from "react";

import {
  Sparkles,
  Send,
  Database,
  AlertTriangle,
  TrendingUp,
  Copy,
} from "lucide-react";

import type { Dataset } from "../../types/dataset";

import {
  calculateStatistics,
} from "../../services/datasetService";

interface Props {
  dataset: Dataset;
}

export default function AIInsights({
  dataset,
}: Props) {
  const [question, setQuestion] = useState("");
  const [response, setResponse] = useState("");

  const statistics = calculateStatistics(dataset);

  const totalCells =
    dataset.rowCount * dataset.columnCount;

  const completeness =
    totalCells > 0
      ? (
          (totalCells - dataset.missingValues) /
          totalCells
        ) * 100
      : 0;

  const insights = [
    {
      title: "Dataset Overview",
      icon: Database,
      description:
        `The dataset contains ${dataset.rowCount} rows ` +
        `and ${dataset.columnCount} columns.`,
    },
    {
      title: "Data Completeness",
      icon: AlertTriangle,
      description:
        `Data completeness is ${completeness.toFixed(2)}%. ` +
        `${dataset.missingValues} missing values detected.`,
    },
    {
      title: "Duplicate Detection",
      icon: Copy,
      description:
        `${dataset.duplicateRows} duplicate rows detected.`,
    },
    ...statistics.map((stat) => ({
      title: `${stat.column} Analysis`,
      icon: TrendingUp,
      description:
        `Average: ${stat.mean?.toFixed(2) ?? "N/A"}. ` +
        `Median: ${stat.median?.toFixed(2) ?? "N/A"}. ` +
        `Minimum: ${stat.min ?? "N/A"}. ` +
        `Maximum: ${stat.max ?? "N/A"}.`,
    })),
  ];

  const suggestions = [
    "Summarize this dataset",
    "Identify data quality issues",
    "Find important trends",
    "Suggest data preprocessing techniques",
  ];

  const handleQuestion = () => {
    if (!question.trim()) return;

    setResponse(
      "Your question is ready for processing. " +
      "LLM-powered analysis will be available after " +
      "connecting the Akka backend and Python AI services."
    );
  };

  return (
    <div className="ai-insights-panel">
      <div className="insights-heading">
        <Sparkles size={24} />

        <div>
          <h3>Automated Data Insights</h3>
          <p>
            Statistical findings generated locally
            from your dataset.
          </p>
        </div>
      </div>

      <div className="insights-grid">
        {insights.map((insight) => {
          const Icon = insight.icon;

          return (
            <div
              className="insight-card"
              key={insight.title}
            >
              <Icon size={22} />

              <h4>{insight.title}</h4>

              <p>{insight.description}</p>
            </div>
          );
        })}
      </div>

      <div className="insights-question-card">
        <h3>Ask AI About Your Data</h3>

        <p>
          Ask natural-language questions about
          your uploaded dataset.
        </p>

        <div className="insight-suggestions">
          {suggestions.map((suggestion) => (
            <button
              key={suggestion}
              onClick={() => {
                setQuestion(suggestion);
                setResponse("");
              }}
            >
              {suggestion}
            </button>
          ))}
        </div>

        <div className="insights-input">
          <input
            value={question}
            placeholder="Ask a question about your data..."
            onChange={(event) => {
              setQuestion(event.target.value);
              setResponse("");
            }}
            onKeyDown={(event) => {
              if (event.key === "Enter") {
                handleQuestion();
              }
            }}
          />

          <button
            disabled={!question.trim()}
            onClick={handleQuestion}
          >
            <Send size={18} />
          </button>
        </div>

        {response && (
          <div className="insights-response">
            <Sparkles size={18} />
            <p>{response}</p>
          </div>
        )}

        <span className="dataset-preview-caption">
          LLM backend integration pending.
        </span>
      </div>
    </div>
  );
}