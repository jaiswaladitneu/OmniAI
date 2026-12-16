# OmniAI design

**Project type:** individual project. **Cluster:** single-node Akka cluster using **cluster singletons**. With a team project, the per-session conversation actors would move to Cluster Sharding, keyed by session id; their messages and persistence already fit that model.

This document explains *why* Akka is the coordinator rather than a forwarding layer, and how each feature behaves under concurrency and failure.

## 1. Division of responsibility

| Concern | Owner | Why |
|---|---|---|
| Conversation history, context-window fitting | Akka (`ConversationActor`) | State lives in one place, and the client sends only the new message |
| Who may use the model, and when | Akka (`InferenceGateActor`) | One Ollama instance is a shared, contended resource |
| Benchmark plan, order, retries, progress, recovery, statistics | Akka (`BenchmarkCoordinatorActor`) | Long-running stateful workflow |
| Insight prompt construction | Akka (`CoordinatorActor`) | Akka decides what the model sees |
| Persistence | Akka (SQLite repositories on dedicated dispatchers) | Durable state behind the actors that own it |
| Running one inference and measuring it | Python (FastAPI) | Stateless, close to the model |

Python never sees a session, an experiment or a queue. It receives one fully built request and returns one result.

## 2. Actor hierarchy

```
/system/singletonManager...
├── omniai-inference-gate          InferenceGateActor           singleton, restart w/ backoff
├── omniai-coordinator             CoordinatorActor             singleton, restart w/ backoff
│     ├── metrics-actor            MetricsActor                 resume (keeps counters)
│     ├── inference-actor          InferenceActor               restart w/ backoff
│     └── conversation-<id>-<n>    ConversationActor (per session) restart w/ backoff
└── omniai-benchmark-coordinator   BenchmarkCoordinatorActor    singleton, restart w/ backoff,
      │                                                         runs on omniai-database-dispatcher
      └── benchmark-worker         BenchmarkWorkerActor         restart w/ backoff
```

## 3. The inference gate

### The problem
Chat, insights and benchmarks all call the same Ollama process. A benchmark measures latency and throughput, so any concurrent chat request inflates its numbers. Without coordination the benchmark results would be wrong, not merely slow.

### The protocol
```
Acquire(leaseId, kind, exclusive, replyTo)  → Granted(leaseId) | Rejected(leaseId, reason)
Release(leaseId)                            (also cancels a request that is still waiting)
GetStatus(replyTo)                          → Status(...)
```

Grant rule, applied from the head of the queue only (strict FIFO):
- a **shared** request fits if no exclusive lease is held and `inUse < permits`;
- an **exclusive** request fits only if nothing is held.

Because each benchmark run is a separate exclusive lease, the benchmark re-enters the queue after every run. A chat that arrived during run *k* is served before run *k+1*. The benchmark's measurements stay clean, and chat waits at most one run.

### Safety
- **Bounded queue**: overflow is rejected immediately (HTTP 503) instead of building unbounded latency.
- **Queue-wait expiry**: requests waiting longer than `max-queue-wait` are rejected.
- **Lease reclamation**: a lease held longer than `lease-timeout` is reclaimed. A lost `Release` cannot deadlock the system.
- **Idempotent**: duplicate `Acquire` is ignored, and `Release` of an unknown id is a no-op.
- **Stale grants** (for example a benchmark cancelled while waiting) are handed straight back by the receiver.

## 4. Chat flow

```
HTTP POST /chat/stream {sessionId, message}
  → CoordinatorActor.ChatMessage
      busy session? → 409
      Acquire(shared) ─► Gate ── Granted ─► ConversationActor.SendMessage
                               └ Rejected ─► 503
  ConversationActor: builds prompt (history pairs that fit 4096 − max_tokens − margin)
      → InferenceActor.GenerateStream → Python → Ollama
      → StreamingSuccess(publisher, completionTarget = this session)
  HTTP route relays NDJSON; on termination → StreamFinished(successful, assistantContent)
  ConversationActor: commit turn (memory + SQLite) only if successful
      → TurnFinished → Coordinator → Release(lease)
```

Properties:
- **Atomic turns**: the user message enters history only together with a successful reply. Stopped, failed or timed-out turns leave no trace.
- **Pair-wise trimming**: history is dropped in user/assistant pairs, so the model never sees an answer without its question.
- **One request per session**: enforced in the coordinator (409), with a second check in the session.
- **Safety timeout**: if a reply never completes (for example the client vanished before the stream started), the session releases itself.

### Persistence and passivation
- History is written through `ConversationRepository` on `omniai-conversation-dispatcher`, which has **one thread**. All writes for all sessions run in issue order, so "reset, then new turn" can never be reordered, and no locks are needed.
- A new session actor starts in a **loading** behaviour: it pipes the SQLite load to itself and **stashes** incoming messages, then `unstashAll` once history arrives.
- After 30 idle minutes the actor asks the coordinator to passivate it. The coordinator removes it from the registry first, then sends `Stop`. A message already in flight therefore always reaches a live actor. If a turn is running, the stop is deferred until it ends.
- Each incarnation gets a unique name suffix, so a restarted session never clashes with an actor that is still stopping.

## 5. Benchmark flow

```
StartBenchmark(config) → validate → build plan:
    for each quantization: warm-ups, then prompts × repetitions
  → persist "running" → fetch model sizes → for each run:
      Acquire(exclusive) → Granted → Worker.ExecuteRun → Python → result
      → Release → (failed and retries left?) retry after backoff
      → record run → checkpoint to SQLite → next run
  → summaries (avg, median, min, max, p95, TTFT, TPOT, tokens/s, size) → persist
```

- **One benchmark at a time** (409 for a second one).
- **Cancel** takes effect between runs, including while waiting for a lease.
- **Checkpoint failure** stops scheduling more runs and marks the experiment failed, so results are never reported without being saved.
- **Restart recovery**: on start, experiments stored as `running` are marked `failed` ("interrupted by backend restart"). The rest of the history is loaded.
- Model sizes are fetched once per experiment and attached to the summaries.

## 6. Insights flow

The browser computes summary statistics (numeric columns, top categorical values, missing values, duplicates) and sends **only those**, never raw rows. `CoordinatorActor` acquires a shared lease, builds a system and user prompt (truncated to a fixed size) and calls the model. The prompt tells the model to answer only from the statistics and to say when they are insufficient.

## 7. Failure handling summary

| Failure | Behaviour |
|---|---|
| Ollama or Python down or erroring | 502 to the client, counted in metrics; benchmark run retried, then recorded as failed |
| Actor throws | Supervisor restarts it with backoff; the conversation reloads history; the benchmark coordinator recovers from SQLite |
| Client disconnects mid-stream | Stream cancelled → turn discarded → lease released |
| Lease never released | Reclaimed after `lease-timeout` |
| Queue full or wait too long | 503, request never reaches Python |
| SQLite write fails (benchmark) | Benchmark stops as failed; no further runs |
| SQLite write fails (chat) | Logged; the in-memory conversation continues |
| Backend restart | Chat history and benchmark history reloaded; running benchmark marked failed |

## 8. Why singletons rather than sharding

This is an individual project, so the brief accepts a singleton cluster. Singletons are also the natural fit for the **gate**, which must be exactly one to give a global view of the single model, and for the **benchmark coordinator**, of which only one may run. Conversation actors are children of the singleton coordinator here. In a multi-node team deployment they would become sharded entities keyed by `sessionId`, with no change to their protocol or persistence.

## 9. Testing strategy

- **Actor tests** (`ActorTestKit`, probes) for each protocol, including timing behaviour: queue expiry, lease reclamation, retry backoff.
- **HTTP integration tests** bind the real routes on a random port, with real actors and SQLite and a stub Python server. A second suite drives the failure paths (502, 409, 503).
- **Python tests** replace Ollama with fakes or `httpx.MockTransport` and cover every endpoint and error branch.
- Coverage: about 89% of lines in Akka (`Main` bootstrap excluded) and 100% in Python.
