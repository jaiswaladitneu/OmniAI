import {
  Rows3,
  Columns3,
  AlertTriangle,
  Copy,
} from "lucide-react";

import type { Dataset } from "../../types/dataset";

interface Props {
  dataset: Dataset;
}

export default function DatasetStats({
  dataset,
}: Props) {
  const stats = [
    {
      label: "Total Rows",
      value: dataset.rowCount,
      icon: Rows3,
      color: "purple",
    },
    {
      label: "Total Columns",
      value: dataset.columnCount,
      icon: Columns3,
      color: "blue",
    },
    {
      label: "Missing Values",
      value: dataset.missingValues,
      icon: AlertTriangle,
      color: "orange",
    },
    {
      label: "Duplicate Rows",
      value: dataset.duplicateRows,
      icon: Copy,
      color: "green",
    },
  ];

  return (
    <div className="dataset-stats-grid">
      {stats.map((stat) => {
        const Icon = stat.icon;

        return (
          <div
            className="dataset-stat-card"
            key={stat.label}
          >
            <div className="dataset-stat-header">
              <span>{stat.label}</span>

              <div
                className={`dataset-stat-icon ${stat.color}`}
              >
                <Icon size={20} />
              </div>
            </div>

            <h2>{stat.value.toLocaleString()}</h2>
          </div>
        );
      })}
    </div>
  );
}