import axios from "axios";

import type { Dataset } from "../types/dataset";
import { calculateStatistics } from "./datasetService";

const BASE_URL =
  import.meta.env.VITE_API_BASE_URL || "http://127.0.0.1:8080";

export interface InsightResponse {
  answer: string;
  latencyMs: number;
}

// Bounded summary sent to Akka; Akka builds the prompt from it
export function summarizeDataset(dataset: Dataset) {
  const categorical = dataset.columns
    .filter((column) => column.type !== "number")
    .slice(0, 15)
    .map((column) => {
      const counts = new Map<string, number>();
      for (const row of dataset.rows) {
        const value = row[column.name];
        if (value === null || value === undefined) continue;
        const key = String(value);
        counts.set(key, (counts.get(key) ?? 0) + 1);
      }
      const top = [...counts.entries()]
        .sort((a, b) => b[1] - a[1])
        .slice(0, 5)
        .map(([value, count]) => ({ value, count }));
      return {
        column: column.name,
        type: column.type,
        distinctValues: counts.size,
        topValues: top,
      };
    });

  return {
    rows: dataset.rowCount,
    columns: dataset.columnCount,
    columnNames: dataset.columns.map((column) => column.name),
    missingValues: dataset.missingValues,
    duplicateRows: dataset.duplicateRows,
    numericColumns: calculateStatistics(dataset).slice(0, 25),
    categoricalColumns: categorical,
  };
}

export async function askDatasetQuestion(
  dataset: Dataset,
  question: string
): Promise<InsightResponse> {
  try {
    const response = await axios.post<InsightResponse>(
      `${BASE_URL}/api/v1/insights`,
      {
        datasetName: dataset.name,
        statistics: summarizeDataset(dataset),
        question,
      },
      { timeout: 200000 }
    );
    return response.data;
  } catch (error) {
    if (axios.isAxiosError(error)) {
      const status = error.response?.status;
      if (status === 503) {
        throw new Error("The server is busy. Please try again in a moment.");
      }
      const message = (error.response?.data as { error?: string })?.error;
      throw new Error(message ?? "Unable to reach the AI service.");
    }
    throw error;
  }
}
