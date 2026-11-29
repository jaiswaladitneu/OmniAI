import { useState } from "react";

import {
  FileText,
  Search,
  Trash2,
  FolderOpen,
} from "lucide-react";

import type {
  KnowledgeDocument,
  DocumentStatus,
} from "../../types/document";

interface Props {
  documents: KnowledgeDocument[];
  onDelete: (id: string) => void;
}

function formatFileSize(bytes: number): string {
  if (bytes < 1024) {
    return `${bytes} B`;
  }

  if (bytes < 1024 * 1024) {
    return `${(bytes / 1024).toFixed(1)} KB`;
  }

  return `${(bytes / (1024 * 1024)).toFixed(1)} MB`;
}

export default function DocumentTable({
  documents,
  onDelete,
}: Props) {
  const [search, setSearch] = useState("");

  const [statusFilter, setStatusFilter] =
    useState<DocumentStatus | "all">("all");

  const filteredDocuments = documents.filter(
    (document) => {
      const matchesSearch = document.name
        .toLowerCase()
        .includes(search.toLowerCase());

      const matchesStatus =
        statusFilter === "all" ||
        document.status === statusFilter;

      return matchesSearch && matchesStatus;
    }
  );

  return (
    <section className="document-table-card">
      <div className="document-table-header">
        <div>
          <h3>Knowledge Base</h3>

          <p>
            Manage and monitor your documents.
          </p>
        </div>

        <div className="document-table-actions">
          <div className="document-search">
            <Search size={17} />

            <input
              type="text"
              placeholder="Search documents..."
              value={search}
              onChange={(event) =>
                setSearch(event.target.value)
              }
            />
          </div>

          <select
            className="document-status-filter"
            value={statusFilter}
            onChange={(event) =>
              setStatusFilter(
                event.target.value as
                  | DocumentStatus
                  | "all"
              )
            }
          >
            <option value="all">All Statuses</option>
            <option value="pending">Pending</option>
            <option value="uploading">Uploading</option>
            <option value="processing">Processing</option>
            <option value="indexed">Indexed</option>
            <option value="failed">Failed</option>
          </select>
        </div>
      </div>

      {filteredDocuments.length === 0 ? (
        <div className="document-empty-state">
          <FolderOpen size={42} />

          <h3>
            {documents.length === 0
              ? "No documents yet"
              : "No matching documents"}
          </h3>

          <p>
            {documents.length === 0
              ? "Add your first document to build your knowledge base."
              : "Try changing your search or filter."}
          </p>
        </div>
      ) : (
        <div className="document-table-wrapper">
          <table className="document-table">
            <thead>
              <tr>
                <th>Document Name</th>
                <th>Size</th>
                <th>Added At</th>
                <th>Chunks</th>
                <th>Status</th>
                <th>Actions</th>
              </tr>
            </thead>

            <tbody>
              {filteredDocuments.map((document) => (
                <tr key={document.id}>
                  <td>
                    <div className="document-name-cell">
                      <FileText size={20} />

                      <div>
                        <strong>{document.name}</strong>
                        <span>{document.type}</span>
                      </div>
                    </div>
                  </td>

                  <td>
                    {formatFileSize(document.size)}
                  </td>

                  <td>
                    {new Date(
                      document.uploadedAt
                    ).toLocaleDateString()}
                  </td>

                  <td>{document.chunks ?? "—"}</td>

                  <td>
                    <span
                      className={`document-status ${document.status}`}
                      title={document.error}
                    >
                      {document.status}
                    </span>
                  </td>

                  <td>
                    <button
                      className="document-delete-button"
                      title="Delete document"
                      aria-label={`Delete ${document.name}`}
                      onClick={() => {
                        if (
                          window.confirm(
                            `Delete ${document.name}?`
                          )
                        ) {
                          onDelete(document.id);
                        }
                      }}
                    >
                      <Trash2 size={17} />
                    </button>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
    </section>
  );
}