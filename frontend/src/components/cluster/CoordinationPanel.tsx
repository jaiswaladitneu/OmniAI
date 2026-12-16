import { useEffect, useState } from "react";
import axios from "axios";
import {
  ArrowDown,
  BrainCircuit,
  FlaskConical,
  Lock,
  MessagesSquare,
  Server,
  ShieldCheck,
} from "lucide-react";

const BASE_URL =
  import.meta.env.VITE_API_BASE_URL || "http://127.0.0.1:8080";

interface LeaseInfo {
  leaseId: string;
  kind: string;
  exclusive: boolean;
  ageMs: number;
}

interface Coordination {
  gate: {
    permits: number;
    inUse: number;
    exclusiveHeld: boolean;
    queued: number;
    maxQueue: number;
    active: LeaseInfo[];
    waiting: LeaseInfo[];
    totalGranted: number;
    totalRejected: number;
    totalExpired: number;
    totalReclaimed: number;
  };
  chat: {
    liveSessions: number;
    busySessions: number;
    waitingForGate: number;
  };
  runningBenchmark: {
    completedRuns: number;
    totalRuns: number;
    currentQuantization: string | null;
  } | null;
  benchmarksStored: number;
}

function LeaseList({ title, leases }: { title: string; leases: LeaseInfo[] }) {
  return (
    <div className="lease-list">
      <h4>{title}</h4>
      {leases.length === 0 ? (
        <small>None</small>
      ) : (
        leases.map((lease) => (
          <div className={`lease-item lease-${lease.kind}`} key={lease.leaseId}>
            {lease.exclusive && <Lock size={12} />}
            <span>{lease.kind}</span>
            <small>{(lease.ageMs / 1000).toFixed(1)} s</small>
          </div>
        ))
      )}
    </div>
  );
}

// Live view of what Akka is coordinating, refreshed every second
export default function CoordinationPanel() {
  const [data, setData] = useState<Coordination | null>(null);
  const [error, setError] = useState(false);

  useEffect(() => {
    let disposed = false;
    let timer: ReturnType<typeof setTimeout> | undefined;

    async function poll() {
      try {
        const response = await axios.get<Coordination>(
          `${BASE_URL}/api/v1/coordination`,
          { timeout: 4000 }
        );
        if (!disposed) {
          setData(response.data);
          setError(false);
        }
      } catch {
        if (!disposed) setError(true);
      } finally {
        if (!disposed) timer = setTimeout(poll, 1000);
      }
    }

    void poll();
    return () => {
      disposed = true;
      if (timer) clearTimeout(timer);
    };
  }, []);

  const gate = data?.gate;
  const slots = gate
    ? Array.from({ length: gate.permits }, (_, i) =>
        gate.exclusiveHeld ? "exclusive" : i < gate.inUse ? "used" : "free"
      )
    : [];

  return (
    <section className="cluster-section">
      <div className="cluster-section-header">
        <div>
          <h2>Live Coordination</h2>
          <p>
            Every inference must hold a lease from the inference gate.
            Benchmark runs take the whole gate so chat cannot skew their timings.
          </p>
        </div>
      </div>

      {error && !data && (
        <div className="cluster-error-banner">Coordination data unavailable.</div>
      )}

      {data && gate && (
        <div className="coordination-grid">
          <div className="actor-topology">
            <div className="actor-node">
              <Server size={22} />
              <strong>Akka HTTP</strong>
              <small>REST + NDJSON streaming</small>
            </div>
            <div className="actor-connector"><ArrowDown size={18} /></div>

            <div className="actor-workers">
              <div className="actor-node actor-coordinator">
                <MessagesSquare size={22} />
                <strong>Coordinator</strong>
                <small>
                  {data.chat.liveSessions} live sessions ·{" "}
                  {data.chat.busySessions} generating
                </small>
                <span className="actor-tag">singleton</span>
              </div>
              <div className="actor-node actor-coordinator">
                <FlaskConical size={22} />
                <strong>Benchmark Coordinator</strong>
                <small>
                  {data.runningBenchmark
                    ? `${data.runningBenchmark.completedRuns}/${data.runningBenchmark.totalRuns} runs · ${data.runningBenchmark.currentQuantization ?? "starting"}`
                    : `idle · ${data.benchmarksStored} stored`}
                </small>
                <span className="actor-tag">singleton</span>
              </div>
            </div>
            <div className="actor-connector"><ArrowDown size={18} /></div>

            <div className={`actor-node gate-node ${gate.exclusiveHeld ? "gate-exclusive" : ""}`}>
              <ShieldCheck size={22} />
              <strong>Inference Gate</strong>
              <div className="gate-slots">
                {slots.map((state, i) => (
                  <span key={i} className={`gate-slot slot-${state}`} />
                ))}
              </div>
              <small>
                {gate.exclusiveHeld
                  ? "Exclusive: benchmark run in progress"
                  : `${gate.inUse}/${gate.permits} permits in use`}
                {" · "}queue {gate.queued}/{gate.maxQueue}
              </small>
              <span className="actor-tag">singleton</span>
            </div>
            <div className="actor-connector"><ArrowDown size={18} /></div>

            <div className="actor-node">
              <BrainCircuit size={22} />
              <strong>Python → Ollama</strong>
              <small>Qwen2.5-1.5B · FP16 / INT8 / INT4</small>
            </div>
          </div>

          <div className="coordination-details">
            <LeaseList title="Running" leases={gate.active} />
            <LeaseList title="Waiting (FIFO)" leases={gate.waiting} />
            <div className="gate-counters">
              <div><strong>{gate.totalGranted}</strong><small>granted</small></div>
              <div><strong>{gate.totalRejected}</strong><small>rejected (queue full)</small></div>
              <div><strong>{gate.totalExpired}</strong><small>expired in queue</small></div>
              <div><strong>{gate.totalReclaimed}</strong><small>leases reclaimed</small></div>
            </div>
          </div>
        </div>
      )}
    </section>
  );
}
