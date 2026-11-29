import { useState } from "react";

import DocumentUploader from "../../components/documents/DocumentUploader";
import DocumentStats from "../../components/documents/DocumentStats";
import DocumentTable from "../../components/documents/DocumentTable";

import type { KnowledgeDocument } from "../../types/document";

import "../../styles/documents.css";

export default function Documents() {
  const [documents, setDocuments] =
    useState<KnowledgeDocument[]>([]);

  const handleFilesSelected = (files: File[]) => {
    const newDocuments: KnowledgeDocument[] =
      files.map((file) => ({
        id: crypto.randomUUID(),
        name: file.name,
        type: file.name.split(".").pop() || "unknown",
        size: file.size,
        uploadedAt: new Date().toISOString(),
        status: "pending",
        chunks: null,
      }));

    setDocuments((previous) => [
      ...previous,
      ...newDocuments,
    ]);
  };

  const handleDelete = (id: string) => {
    setDocuments((previous) =>
      previous.filter((document) => document.id !== id)
    );
  };

  return (
    <div className="documents-page">
      <div className="documents-page-header">
        <h1>Documents</h1>
        <p>Manage your enterprise knowledge base.</p>
      </div>

      <DocumentStats documents={documents} />

      <DocumentUploader
        onFilesSelected={handleFilesSelected}
        existingFiles={documents.map((doc) => doc.name)}
      />

      <DocumentTable
        documents={documents}
        onDelete={handleDelete}
      />
    </div>
  );
}