import Papa from "papaparse";
import ExcelJS from "exceljs";

import type {
  CellValue,
  DataRow,
  Dataset,
  DatasetColumn,
  ColumnType,
  ColumnStatistics,
} from "../types/dataset";

const MAX_FILE_SIZE = 20 * 1024 * 1024;

// Normalize individual cell values
function normalizeValue(value: unknown): CellValue {
  if (value === null || value === undefined) {
    return null;
  }

  if (typeof value === "string") {
    const trimmed = value.trim();

    if (trimmed === "") return null;

    return trimmed;
  }

  if (
    typeof value === "number" ||
    typeof value === "boolean"
  ) {
    return value;
  }

  if (value instanceof Date) {
    return value.toISOString();
  }

  return String(value);
}

// Detect column data type
function detectColumnType(
  values: CellValue[]
): ColumnType {
  const validValues = values.filter(
    (value) => value !== null
  );

  if (validValues.length === 0) {
    return "unknown";
  }

  if (
    validValues.every(
      (value) =>
        typeof value === "number" &&
        Number.isFinite(value)
    )
  ) {
    return "number";
  }

  if (
    validValues.every(
      (value) => typeof value === "boolean"
    )
  ) {
    return "boolean";
  }

  if (
    validValues.every(
      (value) =>
        typeof value === "string" &&
        /^\d{4}-\d{2}-\d{2}/.test(value) &&
        !Number.isNaN(Date.parse(value))
    )
  ) {
    return "date";
  }

  return "string";
}

// Parse CSV files
function parseCSV(
  file: File
): Promise<{ rows: DataRow[]; headers: string[] }> {
  return new Promise((resolve, reject) => {
    Papa.parse<Record<string, unknown>>(file, {
      header: true,
      dynamicTyping: true,
      skipEmptyLines: "greedy",

      transformHeader: (header) => header.trim(),

      complete: (results) => {
        if (results.errors.length > 0) {
          reject(
            new Error(results.errors[0].message)
          );
          return;
        }

        const headers = results.meta.fields ?? [];

        const rows = results.data.map((row) =>
          Object.fromEntries(
            headers.map((header) => [
              header,
              normalizeValue(row[header]),
            ])
          )
        );

        resolve({ rows, headers });
      },

      error: (error) => reject(error),
    });
  });
}

// Parse Excel files
async function parseExcel(
  file: File
): Promise<{ rows: DataRow[]; headers: string[] }> {
  const workbook = new ExcelJS.Workbook();

  const buffer = await file.arrayBuffer();

  await workbook.xlsx.load(buffer);

  const worksheet = workbook.worksheets[0];

  if (!worksheet || worksheet.rowCount === 0) {
    throw new Error("Excel worksheet is empty.");
  }

  const headers: string[] = [];
  const usedHeaders = new Set<string>();

  const headerRow = worksheet.getRow(1);

  for (
    let column = 1;
    column <= worksheet.columnCount;
    column++
  ) {
    const baseName =
      headerRow.getCell(column).text.trim() ||
      `Column_${column}`;

    let name = baseName;
    let suffix = 2;

    while (usedHeaders.has(name)) {
      name = `${baseName}_${suffix++}`;
    }

    usedHeaders.add(name);
    headers.push(name);
  }

  const rows: DataRow[] = [];

  worksheet.eachRow((row, rowNumber) => {
    if (rowNumber === 1) return;

    const entries = headers.map((header, index) => {
      const cell = row.getCell(index + 1);

      let value: unknown = cell.value;

      if (
        value &&
        typeof value === "object" &&
        !(value instanceof Date)
      ) {
        value =
          "result" in value
            ? value.result
            : cell.text;
      }

      return [header, normalizeValue(value)];
    });

    const dataRow = Object.fromEntries(entries);

    if (
      Object.values(dataRow).some(
        (value) => value !== null
      )
    ) {
      rows.push(dataRow);
    }
  });

  return { rows, headers };
}

// Generate dataset profiling information
function profileDataset(
  rows: DataRow[],
  headers: string[]
): DatasetColumn[] {
  return headers.map((header) => {
    const values = rows.map(
      (row) => row[header] ?? null
    );

    return {
      name: header,
      type: detectColumnType(values),

      missingCount: values.filter(
        (value) => value === null
      ).length,

      uniqueCount: new Set(
        values.filter((value) => value !== null)
      ).size,
    };
  });
}

// Count duplicate rows
function countDuplicates(
  rows: DataRow[],
  headers: string[]
): number {
  const seen = new Set<string>();

  let duplicates = 0;

  rows.forEach((row) => {
    const key = JSON.stringify(
      headers.map((header) => row[header] ?? null)
    );

    if (seen.has(key)) {
      duplicates++;
    } else {
      seen.add(key);
    }
  });

  return duplicates;
}

// Main dataset loading function
export async function loadDataset(
  file: File
): Promise<Dataset> {
  if (file.size === 0) {
    throw new Error("The selected file is empty.");
  }

  if (file.size > MAX_FILE_SIZE) {
    throw new Error("File exceeds the 20 MB limit.");
  }

  const extension = file.name
    .split(".")
    .pop()
    ?.toLowerCase();

  let parsedData: {
    rows: DataRow[];
    headers: string[];
  };

  if (extension === "csv") {
    parsedData = await parseCSV(file);
  } else if (extension === "xlsx") {
    parsedData = await parseExcel(file);
  } else {
    throw new Error(
      "Unsupported format. Please upload CSV or XLSX."
    );
  }

  const { rows, headers } = parsedData;

  if (headers.length === 0 || rows.length === 0) {
    throw new Error("No valid dataset records found.");
  }

  const columns = profileDataset(rows, headers);

  return {
    id: crypto.randomUUID(),
    name: file.name,
    size: file.size,
    uploadedAt: new Date().toISOString(),

    columns,
    rows,

    rowCount: rows.length,
    columnCount: headers.length,

    missingValues: columns.reduce(
      (total, column) =>
        total + column.missingCount,
      0
    ),

    duplicateRows: countDuplicates(rows, headers),
  };
}

// Calculate descriptive statistics
export function calculateStatistics(
  dataset: Dataset
): ColumnStatistics[] {
  return dataset.columns
    .filter((column) => column.type === "number")
    .map((column) => {
      const values = dataset.rows
        .map((row) => row[column.name])
        .filter(
          (value): value is number =>
            typeof value === "number" &&
            Number.isFinite(value)
        )
        .sort((a, b) => a - b);

      const count = values.length;

      const mean =
        count > 0
          ? values.reduce(
              (sum, value) => sum + value,
              0
            ) / count
          : null;

      const median =
        count === 0
          ? null
          : count % 2 === 0
            ? (
                values[count / 2 - 1] +
                values[count / 2]
              ) / 2
            : values[Math.floor(count / 2)];

      const variance =
        mean !== null
          ? values.reduce(
              (sum, value) =>
                sum + Math.pow(value - mean, 2),
              0
            ) / count
          : null;

      return {
        column: column.name,
        count,
        mean,
        median,

        standardDeviation:
          variance !== null
            ? Math.sqrt(variance)
            : null,

        min: count > 0 ? values[0] : null,

        max:
          count > 0
            ? values[count - 1]
            : null,

        missingCount: column.missingCount,
      };
    });
}