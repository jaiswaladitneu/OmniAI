import {
  Files,
  CheckCircle,
  Loader,
  Database,
} from "lucide-react";

import type {
  KnowledgeDocument,
} from "../../types/document";

interface Props {
  documents: KnowledgeDocument[];
}

export default function DocumentStats({
  documents,
}: Props) {
  const stats = [
    {
      label: "Total Documents",
      value: documents.length,
      icon: Files,
      color: "purple",
    },
    {
      label: "Indexed Documents",
      value: documents.filter(
        (doc) => doc.status === "indexed"
      ).length,
      icon: CheckCircle,
      color: "green",
    },
    {
      label: "Processing Documents",
      value: documents.filter(
        (doc) =>
          doc.status === "processing" ||
          doc.status === "uploading"
      ).length,
      icon: Loader,
      color: "orange",
    },
    {
      label: "Total Chunks",
      value: documents.reduce(
        (total, doc) => total + (doc.chunks ?? 0),
        0
      ),
      icon: Database,
      color: "blue",
    },
  ];

  return (
    <div className="document-stats-grid">
      {stats.map((stat) => {
        const Icon = stat.icon;

        return (
          <div
            className="document-stat-card"
            key={stat.label}
          >
            <div className="document-stat-header">
              <span>{stat.label}</span>

              <div
                className={`document-stat-icon ${stat.color}`}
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