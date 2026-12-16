-- OmniAI persistent benchmark database schema

-- Enable foreign key enforcement
PRAGMA foreign_keys = ON;

-- Store benchmark experiment information
CREATE TABLE IF NOT EXISTS benchmark_experiments (
    id TEXT PRIMARY KEY,
    name TEXT NOT NULL,
    config_json TEXT NOT NULL,
    status TEXT NOT NULL,
    progress_json TEXT,
    summaries_json TEXT,
    created_at TEXT NOT NULL,
    completed_at TEXT,
    duration_ms INTEGER,
    error TEXT
);

-- Store individual inference runs
CREATE TABLE IF NOT EXISTS benchmark_runs (
    id TEXT PRIMARY KEY,
    experiment_id TEXT NOT NULL,
    model TEXT NOT NULL,
    quantization TEXT NOT NULL,
    prompt TEXT NOT NULL,
    response TEXT,
    repetition INTEGER NOT NULL,
    is_warmup INTEGER NOT NULL
        CHECK (is_warmup IN (0, 1)),
    metrics_json TEXT,
    status TEXT NOT NULL,
    error TEXT,
    timestamp TEXT NOT NULL,

    FOREIGN KEY (experiment_id)
        REFERENCES benchmark_experiments(id)
        ON DELETE CASCADE
);

-- Improve experiment run retrieval performance
CREATE INDEX IF NOT EXISTS idx_runs_experiment_id
ON benchmark_runs(experiment_id);

-- Improve historical experiment retrieval
CREATE INDEX IF NOT EXISTS idx_experiments_created_at
ON benchmark_experiments(created_at);
-- Chat history owned by ConversationActor (one row per message)
CREATE TABLE IF NOT EXISTS conversation_messages (
    session_id TEXT NOT NULL,
    seq INTEGER NOT NULL,
    role TEXT NOT NULL
        CHECK (role IN ('user', 'assistant')),
    content TEXT NOT NULL,
    created_at TEXT NOT NULL,
    PRIMARY KEY (session_id, seq)
);
