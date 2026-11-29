import { useState, useMemo } from "react";

import {
  ResponsiveContainer,
  BarChart,
  Bar,
  LineChart,
  Line,
  ScatterChart,
  Scatter,
  PieChart,
  Pie,
  Cell,
  XAxis,
  YAxis,
  CartesianGrid,
  Tooltip,
  Legend,
} from "recharts";

import type {
  Dataset,
  ChartType,
} from "../../types/dataset";

interface Props {
  dataset: Dataset;
}

const COLORS = [
  "#6366f1",
  "#16a34a",
  "#0891b2",
  "#d97706",
  "#9333ea",
  "#dc2626",
];

export default function DataVisualization({
  dataset,
}: Props) {
  const numericColumns = dataset.columns.filter(
    (column) => column.type === "number"
  );

  const [chartType, setChartType] =
    useState<ChartType>("bar");

  const [xAxis, setXAxis] = useState(
    dataset.columns[0]?.name ?? ""
  );

  const [yAxis, setYAxis] = useState(
    numericColumns[0]?.name ?? ""
  );

  const chartData = useMemo(() => {
    return dataset.rows
      .filter((row) => {
        const y = row[yAxis];

        return (
          typeof y === "number" &&
          Number.isFinite(y) &&
          row[xAxis] != null
        );
      })
      .slice(0, 500)
      .map((row) => ({
        x: row[xAxis],
        y: row[yAxis] as number,
      }));
  }, [dataset, xAxis, yAxis]);

  const pieData = useMemo(() => {
    const grouped = new Map<string, number>();

    chartData.forEach((row) => {
      const name = String(row.x);

      grouped.set(
        name,
        (grouped.get(name) ?? 0) + row.y
      );
    });

    return Array.from(
      grouped,
      ([name, value]) => ({ name, value })
    );
  }, [chartData]);

  if (numericColumns.length === 0) {
    return (
      <div className="dataset-placeholder">
        No numerical columns available for visualization.
      </div>
    );
  }

  const renderChart = () => {
    switch (chartType) {
      case "line":
        return (
          <LineChart data={chartData}>
            <CartesianGrid strokeDasharray="3 3" />
            <XAxis dataKey="x" />
            <YAxis />
            <Tooltip />
            <Legend />
            <Line
              type="monotone"
              dataKey="y"
              name={yAxis}
              stroke="#6366f1"
              strokeWidth={2}
            />
          </LineChart>
        );

      case "scatter":
        return (
          <ScatterChart>
            <CartesianGrid strokeDasharray="3 3" />
            <XAxis
              dataKey="x"
              name={xAxis}
              type="number"
            />
            <YAxis
              dataKey="y"
              name={yAxis}
              type="number"
            />
            <Tooltip />
            <Scatter
              name={yAxis}
              data={chartData}
              fill="#6366f1"
            />
          </ScatterChart>
        );

      case "pie":
        return (
          <PieChart>
            <Pie
              data={pieData}
              dataKey="value"
              nameKey="name"
              outerRadius={120}
              label
            >
              {pieData.map((entry, index) => (
                <Cell
                  key={entry.name}
                  fill={COLORS[index % COLORS.length]}
                />
              ))}
            </Pie>
            <Tooltip />
            <Legend />
          </PieChart>
        );

      default:
        return (
          <BarChart data={chartData}>
            <CartesianGrid strokeDasharray="3 3" />
            <XAxis dataKey="x" />
            <YAxis />
            <Tooltip />
            <Legend />
            <Bar
              dataKey="y"
              name={yAxis}
              fill="#6366f1"
              radius={[6, 6, 0, 0]}
            />
          </BarChart>
        );
    }
  };

  return (
    <div className="visualization-panel">
      <h3>Interactive Data Visualization</h3>

      <p>
        Select a chart type and columns to explore
        your dataset.
      </p>

      <div className="visualization-controls">
        <label>
          Chart Type

          <select
            value={chartType}
            onChange={(event) => {
              const type = event.target.value as ChartType;

              setChartType(type);

              if (type === "scatter") {
                setXAxis(numericColumns[0].name);
              }
            }}
          >
            <option value="bar">Bar Chart</option>
            <option value="line">Line Chart</option>
            <option value="scatter">Scatter Plot</option>
            <option value="pie">Pie Chart</option>
          </select>
        </label>

        <label>
          X-Axis / Category

          <select
            value={xAxis}
            onChange={(event) =>
              setXAxis(event.target.value)
            }
          >
            {(chartType === "scatter"
              ? numericColumns
              : dataset.columns
            ).map((column) => (
              <option
                key={column.name}
                value={column.name}
              >
                {column.name}
              </option>
            ))}
          </select>
        </label>

        <label>
          Y-Axis / Value

          <select
            value={yAxis}
            onChange={(event) =>
              setYAxis(event.target.value)
            }
          >
            {numericColumns.map((column) => (
              <option
                key={column.name}
                value={column.name}
              >
                {column.name}
              </option>
            ))}
          </select>
        </label>
      </div>

      <div className="visualization-chart">
        {chartData.length === 0 ? (
          <p>No valid data for selected columns.</p>
        ) : chartType === "pie" &&
          (pieData.some((item) => item.value < 0) ||
            pieData.every((item) => item.value === 0)) ? (
          <p>
            Pie charts require non-negative totals
            and at least one positive total.
          </p>
        ) : (
          <ResponsiveContainer width="100%" height={380}>
            {renderChart()}
          </ResponsiveContainer>
        )}
      </div>

      <p className="dataset-preview-caption">
        Showing {chartData.length} valid records.
        Maximum 500 records per chart.
      </p>
    </div>
  );
}