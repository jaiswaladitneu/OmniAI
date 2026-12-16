# OmniAI

An AI platform where **Akka does the orchestration** and a local LLM does the inference. Akka decides what runs, when, in what order and with what context. The Python service only runs one inference at a time and returns the metrics.

Main features:
- **Chat playground** with streaming replies, TTFT/TPOT metrics and server-side conversation history.
- **Quantization benchmarks** comparing FP16, INT8 and INT4 builds of Qwen2.5-1.5B, with results saved in SQLite.
- **Cluster dashboard** showing Akka cluster state and inference metrics.

## Architecture

```
React (Vite, :5173)
      │  REST / NDJSON streaming
      ▼
Akka backend (Java 21, Akka Typed + HTTP, :8080)   ← orchestration, state, scheduling
      │  HTTP (one inference per call)
      ▼
FastAPI service (:8000)  ──►  Ollama (:11434)  ──►  Qwen2.5-1.5B (FP16 / INT8 / INT4)
```

The Akka node is a single-node cluster. Both coordinators run as **cluster singletons**.

### Actor hierarchy

```
OmniAICluster
├── omniai-coordinator (singleton)            chat entry point
│   ├── conversation-<session>-<n>            one per chat session
│   ├── inference-actor                       calls Python, records metrics
│   └── metrics-actor                         request counts and latency
└── omniai-benchmark-coordinator (singleton)  runs on the SQLite dispatcher
    └── benchmark-worker                      executes one run at a time
```

### What Akka coordinates

**Chat**
- `ConversationActor` holds the history of each session. The client sends only a `sessionId` and the new message. The actor builds the prompt and keeps the most recent user/assistant pairs that fit the 4096-token context window.
- Each session handles one request at a time. A second message gets HTTP 409.
- A turn is added to history only after a successful reply. Failed, cancelled and timed-out turns are dropped. For streaming, the reply text comes from the final `done` event.
- Idle sessions are removed after 30 minutes. The coordinator stops routing to a session before it stops, so no message is lost.
- `CoordinatorActor` does admission control across sessions: at most 2 concurrent inferences, a queue of 10, and a 60 s queue wait. Beyond that the request gets HTTP 503. Slots are freed when sessions report that a turn ended.

**Benchmarks**
- `BenchmarkCoordinatorActor` builds the whole run plan (quantizations × warm-ups × prompts × repetitions) and sends one run at a time so latency numbers are comparable.
- It tracks progress, handles cancellation between runs, ignores late results from older experiments, and refuses to start a second benchmark or delete a running one.
- A failed run is recorded and the benchmark continues.
- Progress is saved to SQLite after every step. On restart, interrupted benchmarks are marked as failed and history is reloaded.
- Summaries (average, percentiles, throughput and similar) are computed in Akka by `BenchmarkMetricsAggregator`, not in Python.

## Requirements

- Java 21 and Maven
- Python 3.11+
- Node 20+
- [Ollama](https://ollama.com) with the models below

```bash
ollama pull qwen2.5:1.5b                      # INT4
ollama pull qwen2.5:1.5b-instruct-q8_0        # INT8
ollama pull qwen2.5:1.5b-instruct-fp16        # FP16
```

## Run

Start the services in this order, each in its own terminal.

```bash
# 1. Ollama
ollama serve

# 2. Python inference service  (http://127.0.0.1:8000)
cd ai-services
python -m venv .venv && source .venv/bin/activate
pip install -r requirements.txt
uvicorn app.main:app --port 8000

# 3. Akka backend  (http://127.0.0.1:8080)
cd akka-backend
mvn compile exec:java

# 4. Frontend  (http://localhost:5173)
cd frontend
npm install
npm run dev
```

Check that it works: `curl http://127.0.0.1:8080/health` and `curl http://127.0.0.1:8000/health`.

## API (Akka, port 8080)

| Method | Path | Purpose |
|---|---|---|
| POST | `/api/v1/chat` | Chat reply. Body: `{sessionId, message, quantization, temperature, max_tokens}` |
| POST | `/api/v1/chat/stream` | Same, streamed as NDJSON (`token`, `done`, `error` events) |
| GET | `/api/v1/chat/sessions/{id}` | History held by Akka |
| DELETE | `/api/v1/chat/sessions/{id}` | Clear a session (409 while generating) |
| POST | `/api/v1/benchmarks` | Start a benchmark |
| GET | `/api/v1/benchmarks` | List benchmarks |
| GET | `/api/v1/benchmarks/{id}` | One benchmark, with live progress |
| POST | `/api/v1/benchmarks/{id}/cancel` | Cancel a running benchmark |
| DELETE | `/api/v1/benchmarks/{id}` | Delete a finished benchmark |
| GET | `/api/v1/metrics` | Inference metrics |
| GET | `/api/v1/cluster` | Cluster membership |
| GET | `/health` | Liveness |

Error codes for chat: 400 invalid request, 409 session busy, 502 inference failed, 503 server busy.

## Configuration

Akka settings are in `akka-backend/src/main/resources/application.conf`:

| Setting | Default | Meaning |
|---|---|---|
| `omniai.python.base-url` | `http://127.0.0.1:8000` | Python service |
| `omniai.conversation.context-window-tokens` | 4096 | Must match `num_ctx` in the Python service |
| `omniai.conversation.idle-timeout` | 30 minutes | When idle sessions are removed |
| `omniai.admission.max-concurrent` | 2 | Parallel inferences |
| `omniai.admission.max-queue` | 10 | Waiting requests before 503 |
| `omniai.admission.max-queue-wait` | 60 seconds | Longest wait in the queue |
| `omniai.database.url` | `jdbc:sqlite:data/omniai.db` | Benchmark storage |

Python settings (`OLLAMA_BASE_URL`, `OLLAMA_TIMEOUT`) come from environment variables or `ai-services/.env`.

## Tests

```bash
cd akka-backend && mvn test
```

The actor tests cover conversation history, one-request-at-a-time, dropped failed turns, context trimming, and admission control (running, queued and rejected requests).

## Limitations

- The Documents and Data Analysis pages run only in the browser. They don't use Akka or the LLM, and the "AI Insights" box is a placeholder.
- RAG retrieval and file attachments in the playground are not connected yet.
- Chat and benchmarks share one Ollama instance but not the same concurrency limit.
- Conversation history is kept in memory and is lost when the backend restarts.
- The cluster has one node. The singleton setup would also work with more nodes, but this has not been tested.
