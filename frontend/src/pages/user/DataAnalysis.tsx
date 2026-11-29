import StatisticalSummary from "../../components/data-analysis/StatisticalSummary";
import { useState } from "react";
import DataVisualization from "../../components/data-analysis/DataVisualization";

import AIInsights from "../../components/data-analysis/AIInsights";

import {
  FileSpreadsheet,
  X,
  Table2,
  ChartColumn,
  ChartNoAxesCombined,
  Sparkles,
} from "lucide-react";

import DatasetUploader from "../../components/data-analysis/DatasetUploader";
import DatasetStats from "../../components/data-analysis/DatasetStats";

import type { Dataset } from "../../types/dataset";

import "../../styles/data-analysis.css";

type Tab =
  | "preview"
  | "statistics"
  | "visualizations"
  | "insights";

const tabs = [
  {
    id: "preview",
    label: "Data Preview",
    icon: Table2,
  },
  {
    id: "statistics",
    label: "Statistics",
    icon: ChartNoAxesCombined,
  },
  {
    id: "visualizations",
    label: "Visualizations",
    icon: ChartColumn,
  },
  {
    id: "insights",
    label: "AI Insights",
    icon: Sparkles,
  },
] as const;

export default function DataAnalysis() {
  const [dataset, setDataset] =
    useState<Dataset | null>(null);

  const [activeTab, setActiveTab] =
    useState<Tab>("preview");

  return (
    <div className="data-analysis-page">
      <div className="data-analysis-header">
        <h1>Data Analysis</h1>

        <p>
          Explore, visualize and analyze your
          business data with AI.
        </p>
      </div>

      <DatasetUploader
        onDatasetLoaded={(data) => {
          setDataset(data);
          setActiveTab("preview");
        }}
      />

      {dataset && (
        <>
          <div className="dataset-file-card">
            <div className="dataset-file-icon">
              <FileSpreadsheet size={24} />
            </div>

            <div className="dataset-file-info">
              <strong>{dataset.name}</strong>

              <span>
                {(dataset.size / 1024).toFixed(1)} KB
                {" · "}
                {dataset.rowCount.toLocaleString()} rows
                {" · "}
                {dataset.columnCount} columns
              </span>
            </div>

            <button
              className="dataset-remove-button"
              aria-label="Remove dataset"
              onClick={() => setDataset(null)}
            >
              <X size={19} />
            </button>
          </div>

          <DatasetStats dataset={dataset} />

          <div className="dataset-content-card">
            <div className="dataset-tabs">
              {tabs.map((tab) => {
                const Icon = tab.icon;

                return (
                  <button
                    key={tab.id}
                    className={`dataset-tab ${
                      activeTab === tab.id
                        ? "active"
                        : ""
                    }`}
                    onClick={() => setActiveTab(tab.id)}
                  >
                    <Icon size={17} />
                    {tab.label}
                  </button>
                );
              })}
            </div>

            <div className="dataset-tab-content">
              {activeTab === "preview" ? (
                <div className="dataset-preview-wrapper">
                  <table className="dataset-preview-table">
                    <thead>
                      <tr>
                        {dataset.columns.map((column) => (
                          <th key={column.name}>
                            {column.name}
                          </th>
                        ))}
                      </tr>
                    </thead>

                    <tbody>
                      {dataset.rows
                        .slice(0, 10)
                        .map((row, index) => (
                          <tr key={index}>
                            {dataset.columns.map(
                              (column) => (
                                <td key={column.name}>
                                  {String(
                                    row[column.name] ?? "—"
                                  )}
                                </td>
                              )
                            )}
                          </tr>
                        ))}
                    </tbody>
                  </table>
ollama --version
                  <p className="dataset-preview-caption">
                    Showing first{" "}
                    {Math.min(10, dataset.rowCount)} of{" "}
                    {dataset.rowCount} rows
                  </p>
                                </div>
              ) : activeTab === "statistics" ? (
                <StatisticalSummary dataset={dataset} />
              ) : activeTab === "visualizations" ? (
                <DataVisualization
                  key={dataset.id}
                  dataset={dataset}
                />
              ) : (
                <AIInsights
                  key={dataset.id}
                  dataset={dataset}
                />
              )}
            </div>
          </div>
        </>
      )}
    </div>
  );
}