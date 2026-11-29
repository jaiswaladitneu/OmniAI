import { useMemo } from "react";
import {
  ChartNoAxesCombined,
  Database,
} from "lucide-react";

import type { Dataset } from "../../types/dataset";

import {
  calculateStatistics,
} from "../../services/datasetService";

interface Props {
  dataset: Dataset;
}

function formatNumber(value: number | null): string {
  if (value === null) return "—";

  return value.toLocaleString(undefined, {
    maximumFractionDigits: 2,
  });
}

export default function StatisticalSummary({
  dataset,
}: Props) {
  const statistics = useMemo(
    () => calculateStatistics(dataset),
    [dataset]
  );

  return (
    <div className="statistical-summary">

      <section className="statistics-section">
        <div className="statistics-heading">
          <ChartNoAxesCombined size={20} />

          <div>
            <h3>Descriptive Statistics</h3>
            <p>
              Statistical analysis of numerical columns.
            </p>
          </div>
        </div>

        {statistics.length === 0 ? (
          <div className="dataset-placeholder">
            No numerical columns detected.
          </div>
        ) : (
          <div className="statistics-table-wrapper">
            <table className="statistics-table">
              <thead>
                <tr>
                  <th>Column</th>
                  <th>Count</th>
                  <th>Mean</th>
                  <th>Median</th>
                  <th>Std. Deviation</th>
                  <th>Minimum</th>
                  <th>Maximum</th>
                  <th>Missing</th>
                </tr>
              </thead>

              <tbody>
                {statistics.map((stat) => (
                  <tr key={stat.column}>
                    <td>
                      <strong>{stat.column}</strong>
                    </td>
                    <td>{stat.count}</td>
                    <td>{formatNumber(stat.mean)}</td>
                    <td>{formatNumber(stat.median)}</td>
                    <td>
                      {formatNumber(stat.standardDeviation)}
                    </td>
                    <td>{formatNumber(stat.min)}</td>
                    <td>{formatNumber(stat.max)}</td>
                    <td>{stat.missingCount}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </section>

      <section className="statistics-section">
        <div className="statistics-heading">
          <Database size={20} />

          <div>
            <h3>Column Profiling</h3>
            <p>
              Data types, uniqueness and completeness.
            </p>
          </div>
        </div>

        <div className="statistics-table-wrapper">
          <table className="statistics-table">
            <thead>
              <tr>
                <th>Column</th>
                <th>Data Type</th>
                <th>Unique Values</th>
                <th>Missing Values</th>
                <th>Completeness</th>
              </tr>
            </thead>

            <tbody>
              {dataset.columns.map((column) => {
                const completeness =
                  dataset.rowCount > 0
                    ? (
                        (dataset.rowCount -
                          column.missingCount) /
                        dataset.rowCount
                      ) * 100
                    : 0;

                return (
                  <tr key={column.name}>
                    <td>
                      <strong>{column.name}</strong>
                    </td>

                    <td>
                      <span
                        className={`column-type ${column.type}`}
                      >
                        {column.type}
                      </span>
                    </td>

                    <td>{column.uniqueCount}</td>
                    <td>{column.missingCount}</td>

                    <td>
                      <div className="completeness-cell">
                        <span>
                          {completeness.toFixed(1)}%
                        </span>

                        <div className="completeness-track">
                          <div
                            className="completeness-fill"
                            style={{
                              width: `${completeness}%`,
                              background:
                                completeness === 100
                                  ? "#16a34a"
                                  : completeness >= 80
                                    ? "#d97706"
                                    : "#dc2626",
                            }}
                          />
                        </div>
                      </div>
                    </td>
                  </tr>
                );
              })}
            </tbody>
          </table>
        </div>
      </section>
    </div>
  );
}