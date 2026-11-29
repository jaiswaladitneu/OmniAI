export type ColumnType =
  | "number"
  | "string"
  | "boolean"
  | "date"
  | "unknown";

export type CellValue =
  | string
  | number
  | boolean
  | null;

export type DataRow = Record<string, CellValue>;

export interface DatasetColumn {
  name: string;
  type: ColumnType;
  missingCount: number;
  uniqueCount: number;
}

export interface Dataset {
  id: string;
  name: string;
  size: number;
  uploadedAt: string;
  columns: DatasetColumn[];
  rows: DataRow[];
  rowCount: number;
  columnCount: number;
  missingValues: number;
  duplicateRows: number;
}

export interface ColumnStatistics {
  column: string;
  count: number;
  mean: number | null;
  median: number | null;
  standardDeviation: number | null;
  min: number | null;
  max: number | null;
  missingCount: number;
}

export type ChartType =
  | "bar"
  | "line"
  | "scatter"
  | "pie";

export interface ChartConfig {
  type: ChartType;
  xAxis: string;
  yAxis: string;
  title: string;
}

export interface AIInsight {
  id: string;
  question: string;
  answer: string;
  timestamp: string;
  latency: number | null;
}