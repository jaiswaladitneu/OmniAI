# OmniAI

**Individual project.** Built with **Akka (Java, Typed actors, Cluster, HTTP, Streams)** and a **local LLM** (Qwen2.5-1.5B via Ollama). As an individual project it runs as a **single-node Akka cluster with cluster singletons**, as the brief allows. A team project would use Cluster Sharding instead.

OmniAI is an LLM platform in which **Akka does the coordination and Python only runs inference**. Akka decides what runs, when, in what order, with what context and with how much of the model's capacity. The Python service is stateless and handles one inference per call.

| Feature | What Akka coordinates |
|---|---|
| **AI Playground** (streaming chat) | Per-session actors own and persist the history, fit it to the context window, allow one request at a time per session and admit requests through the gate |
| **Quantization Experiments** (FP16 / INT8 / INT4) | Plans every run, takes exclusive model access per run, retries transient failures, checkpoints to SQLite, recovers after restart, computes the statistics |
| **Data Analysis insights** | Builds a bounded prompt from dataset statistics and runs it through the gate |
| **Akka Cluster page** | Live view of leases, the queue, sessions and benchmark progress |

## What makes it different: the inference gate

All three features share **one Ollama instance**. Left uncoordinated, a chat request arriving during a benchmark slows that run down and **corrupts the latency measurement** the benchmark exists to produce.

`InferenceGateActor` is a cluster singleton acting as a lease-based semaphore. Every inference must hold a lease from it:

- **Shared leases** (chat, insights): up to `permits` run in parallel.
- **Exclusive leases** (each benchmark run): granted only when nothing else runs, and block everything else while held. Benchmark timings are therefore never skewed by other traffic.
- **Strict FIFO**: a waiting benchmark is never overtaken by later chats, and the benchmark re-queues for each run, so chat is served *between* runs. Neither side starves.
- **Bounded queue** (HTTP 503 when full), **queue-wait expiry**, and **lease reclamation** if a holder never releases.

You can watch this live on the Akka Cluster page: during a benchmark the gate turns amber ("Exclusive") and chat requests appear under "Waiting (FIFO)".

## Architecture

```
React (Vite, :5173)
      │ REST / NDJSON streaming
      ▼
Akka backend (Java 21, :8080) ── single-node cluster ── SQLite (benchmarks + chat history)
  ├── omniai-inference-gate          (singleton)  lease-based admission to the model
  ├── omniai-coordinator             (singleton)  sessions, chat + insight admission
  │     ├── conversation-<session>-<n>            one per chat session (passivates when idle)
  │     ├── inference-actor                       calls Python, records metrics
  │     └── metrics-actor                         request counts and latency
  └── omniai-benchmark-coordinator   (singleton)  benchmark planning and execution
        └── benchmark-worker                      one run at a time
      │ HTTP, one inference per call
      ▼
FastAPI (:8000) ──► Ollama (:11434) ──► Qwen2.5-1.5B  FP16 / INT8 / INT4
```

Design decisions, message flows and failure handling are explained in **[docs/DESIGN.md](docs/DESIGN.md)**. A five-minute walkthrough is in **[docs/DEMO.md](docs/DEMO.md)**.

### Fault tolerance

- **Supervision**: the singletons and stateless children restart with exponential backoff. `MetricsActor` resumes so it keeps its counters.
- **Benchmark recovery**: progress is checkpointed after every run. After a restart, interrupted benchmarks are marked as failed and history is reloaded.
- **Retries**: a failed benchmark run is retried with backoff (`omniai.benchmark.max-retries`) before it is recorded as failed.
- **Durable chat**: history is written to SQLite on a dedicated single-threaded dispatcher, so writes stay in order. It is reloaded asynchronously when a session actor starts, and messages that arrive meanwhile are stashed. History survives passivation, crashes and full restarts.
- **Blocking I/O isolation**: SQLite work runs on dedicated dispatchers, never on Akka's default threads.
- **Stuck requests**: a session releases itself if a reply never completes, and the gate reclaims leases that are never released.

## Requirements

- Java 21+ and Maven
- Python 3.11+
- Node 20+
- [Ollama](https://ollama.com) with these models:

```bash
ollama pull qwen2.5:1.5b                      # INT4
ollama pull qwen2.5:1.5b-instruct-q8_0        # INT8
ollama pull qwen2.5:1.5b-instruct-fp16        # FP16
```

## Run

**Quick start:** `./start.sh` starts everything and waits until it's ready. `./stop.sh` stops it, and `./restart-akka.sh` restarts only the backend. For a presentation, follow [docs/PRESENTATION_RUNBOOK.md](docs/PRESENTATION_RUNBOOK.md).

**Manual start:** start the services in this order, each in its own terminal:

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

Check that it works: `curl http://127.0.0.1:8080/health` and `curl http://127.0.0.1:8080/api/v1/coordination`.

## Tests and coverage

```bash
# Akka: 33 tests (actors, HTTP integration over real sockets, failure paths)
cd akka-backend && mvn test
# Coverage report: target/site/jacoco/index.html

# Python: 64 tests
cd ai-services && pip install -r requirements-dev.txt
pytest --cov=app --cov-report=term-missing
```

| Suite | Tests | Coverage |
|---|---|---|
| Akka backend (JaCoCo, excluding the `Main` bootstrap) | 33 | 88.8% lines, 95.2% methods |
| Python service (pytest-cov) | 64 | 100% lines |

What the tests prove:
- **Gate**: permits, exclusive leases, FIFO (no overtaking), queue full, waiting-lease cancel, queue expiry, lease reclamation.
- **Conversation**: history and context trimming, one request at a time, failed and streamed turns, **history reloaded after an actor restart**, reset, deferred stop.
- **Benchmarks**: whole plan executed and persisted, validation, single active benchmark, **retry once then succeed**, retries exhausted, cancel while holding an **exclusive lease**, lease returned, delete rules, recovery of interrupted benchmarks.
- **HTTP end to end** (real sockets, stub Python): chat with Akka-held history, streaming, sessions, insights (prompt built by Akka), benchmark lifecycle, coordination, metrics, cluster, health, plus Python failures (502), a busy session (409) and a full gate (503).

## API (Akka, port 8080)

| Method | Path | Purpose |
|---|---|---|
| POST | `/api/v1/chat` | Chat reply. Body: `{sessionId, message, quantization, temperature, max_tokens}` |
| POST | `/api/v1/chat/stream` | Same, streamed as NDJSON (`token`, `done`, `error`) |
| GET | `/api/v1/chat/sessions/{id}` | History held by Akka |
| DELETE | `/api/v1/chat/sessions/{id}` | Clear a session (409 while generating) |
| POST | `/api/v1/insights` | `{datasetName, statistics, question}`, answered by the LLM |
| GET | `/api/v1/coordination` | Live gate, session and benchmark state |
| POST | `/api/v1/benchmarks` | Start a benchmark (202; 409 if one is running) |
| GET | `/api/v1/benchmarks` | List benchmarks |
| GET | `/api/v1/benchmarks/{id}` | One benchmark with live progress |
| POST | `/api/v1/benchmarks/{id}/cancel` | Cancel a running benchmark |
| DELETE | `/api/v1/benchmarks/{id}` | Delete a finished benchmark |
| GET | `/api/v1/metrics` | Inference metrics |
| GET | `/api/v1/cluster` | Cluster membership |
| GET | `/health` | Liveness |

Error codes: 400 invalid request, 409 session busy or benchmark already running, 502 inference failed, 503 gate queue full or wait expired.

## Configuration

Akka settings live in `akka-backend/src/main/resources/application.conf`:

| Setting | Default | Meaning |
|---|---|---|
| `omniai.gate.permits` | 2 | Parallel shared leases (chat, insights) |
| `omniai.gate.max-queue` | 20 | Waiting requests before 503 |
| `omniai.gate.max-queue-wait` | 60 s | Longest wait for a lease |
| `omniai.gate.lease-timeout` | 240 s | A lease held longer than this is reclaimed |
| `omniai.benchmark.max-retries` | 1 | Retries per failed benchmark run |
| `omniai.benchmark.retry-backoff` | 2 s | Delay before a retry |
| `omniai.conversation.context-window-tokens` | 4096 | Must match `num_ctx` in the Python service |
| `omniai.conversation.idle-timeout` | 30 min | Idle session actors passivate (history stays in SQLite) |
| `omniai.database.url` | `jdbc:sqlite:data/omniai.db` | Storage |

Python settings (`OLLAMA_BASE_URL`, `OLLAMA_TIMEOUT`) come from environment variables or `ai-services/.env`.

## Limitations

- The cluster runs on one node, as allowed for an individual project. The singleton design would work on more nodes, but this is not tested.
- Token counts for context trimming are estimated at about 4 characters per token, with a safety margin.
- RAG retrieval and file attachments in the playground are not implemented.
- Insights send summary statistics, not raw rows. That protects data and bounds the prompt, but means questions about individual records can't be answered.
