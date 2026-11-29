import {
  Network,
  Cpu,
  Activity,
  Server,
  ArrowDown,
  BrainCircuit,
} from "lucide-react";

export default function ActorTopology() {
  return (
    <section className="cluster-section">
      <div className="cluster-section-header">
        <div>
          <h2>Actor Topology</h2>
          <p>OmniAI actor architecture and communication</p>
        </div>
      </div>

      <div className="actor-topology">

        <div className="actor-node">
          <Server size={24} />
          <strong>Akka HTTP Gateway</strong>
          <small>REST API · Port 8080</small>
        </div>

        <div className="actor-connector">
          <ArrowDown size={22} />
        </div>

        <div className="actor-node actor-coordinator">
          <Network size={26} />
          <strong>Coordinator Actor</strong>
          <small>Cluster Singleton</small>
          <span className="actor-tag">
            Request Orchestration
          </span>
        </div>

        <div className="actor-connector">
          <ArrowDown size={22} />
        </div>

        <div className="actor-workers">

          <div className="actor-node">
            <Cpu size={24} />
            <strong>Inference Actor</strong>
            <small>Asynchronous inference</small>
            <span className="actor-tag">
              Model Execution
            </span>
          </div>

          <div className="actor-node">
            <Activity size={24} />
            <strong>Metrics Actor</strong>
            <small>Request and latency tracking</small>
            <span className="actor-tag">
              Observability
            </span>
          </div>

        </div>

        <div className="actor-communication">
          Inference Actor → Metrics Actor
          <small>
            RequestStarted · RequestSucceeded · RequestFailed
          </small>
        </div>

        <div className="actor-connector">
          <ArrowDown size={22} />
          <small>Inference requests only</small>
        </div>

        <div className="actor-node actor-external">
          <BrainCircuit size={24} />
          <strong>Python AI Services</strong>
          <small>FastAPI · Port 8000</small>
        </div>

        <div className="actor-connector">
          <ArrowDown size={22} />
        </div>

        <div className="actor-node actor-external">
          <Cpu size={24} />
          <strong>Ollama Inference Engine</strong>
          <small>FP16 · INT8 · INT4</small>
        </div>

      </div>

      <div className="cluster-note">
        Architecture visualization of configured components.
        Individual actor health is not monitored by this view.
      </div>
    </section>
  );
}