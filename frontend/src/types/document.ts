export type DocumentStatus =
  | "pending"
  | "uploading"
  | "processing"
  | "indexed"
  | "failed";

export interface KnowledgeDocument {
  id: string;
  name: string;
  type: string;
  size: number;
  uploadedAt: string;
  status: DocumentStatus;
  chunks: number | null;
  error?: string;
}

export interface ChunkingConfig {
  chunkSize: number;
  chunkOverlap: number;
  strategy: "fixed" | "recursive" | "semantic";
}

export interface DocumentStats {
  totalDocuments: number;
  indexedDocuments: number;
  processingDocuments: number;
  failedDocuments: number;
  totalChunks: number;
  totalSize: number;
}