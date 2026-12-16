package com.omniai.actors;

import akka.actor.typed.ActorRef;
import akka.actor.typed.Behavior;
import akka.actor.typed.javadsl.AbstractBehavior;
import akka.actor.typed.javadsl.ActorContext;
import akka.actor.typed.javadsl.Behaviors;
import akka.actor.typed.javadsl.Receive;
import akka.actor.typed.javadsl.TimerScheduler;
import akka.actor.typed.SupervisorStrategy;

import com.omniai.models.BenchmarkModels.*;
import com.omniai.repository.BenchmarkRepository;
import com.omniai.services.PythonBenchmarkClient;
import com.omniai.utils.BenchmarkMetricsAggregator;

import java.time.Duration;
import java.time.Instant;
import java.util.*;

public class BenchmarkCoordinatorActor
    extends AbstractBehavior<BenchmarkCoordinatorActor.Command> {

    public interface Command {
    }

    // Start a new experiment
    public record StartBenchmark(
        BenchmarkConfig config,
        ActorRef<BenchmarkReply> replyTo
    ) implements Command {
    }

    // Retrieve an individual experiment
    public record GetBenchmark(
        String benchmarkId,
        ActorRef<BenchmarkReply> replyTo
    ) implements Command {
    }

    // Retrieve experiment history
    public record ListBenchmarks(
        ActorRef<List<BenchmarkExperiment>> replyTo
    ) implements Command {
    }

    // Request cancellation
    public record CancelBenchmark(
        String benchmarkId,
        ActorRef<BenchmarkReply> replyTo
    ) implements Command {
    }

    // Delete an inactive experiment
    public record DeleteBenchmark(
        String benchmarkId,
        ActorRef<BenchmarkReply> replyTo
    ) implements Command {
    }

    // Common response structure
    public record BenchmarkReply(
        boolean success,
        BenchmarkExperiment experiment,
        String error
    ) {
    }

    // Internal: answer from the inference gate
    private record GateReply(
        InferenceGateActor.Response response
    ) implements Command {
    }

    // Internal: (re)request a gate lease for the current run
    private record AcquireLease(
        String benchmarkId
    ) implements Command {
    }

    // Internal worker response
    private record WorkerResult(
        BenchmarkWorkerActor.Result result
    ) implements Command {
    }

    // Actor-owned experiment state
    private final Map<String, BenchmarkExperiment> experiments =
        new LinkedHashMap<>();

    private final Queue<BenchmarkRunRequest> pendingRuns =
        new ArrayDeque<>();

    private final ActorRef<BenchmarkWorkerActor.Command> worker;

    private final ActorRef<BenchmarkWorkerActor.Result> workerAdapter;

    private String activeBenchmarkId;
    private final PythonBenchmarkClient pythonClient;
    private final BenchmarkRepository repository;

    private Map<String, Double> modelSizes = Map.of();

    private record ModelSizesLoaded(
        String benchmarkId,
        Map<String, Double> sizes,
        Throwable error
    ) implements Command {
    }

    private BenchmarkRunRequest currentRun;

    private long startTime;

    private boolean cancellationRequested;

    private final ActorRef<InferenceGateActor.Command> gate;
    private final ActorRef<InferenceGateActor.Response> gateAdapter;
    private final TimerScheduler<Command> timers;
    private final int maxRetries;
    private final Duration retryBackoff;

    // Lease requested or held for the current run (null if none)
    private String currentLeaseId;
    private boolean leaseHeld;

    // Retries already used for the current run
    private int currentAttempt;

    public static Behavior<Command> create(
        PythonBenchmarkClient pythonClient,
        BenchmarkRepository repository,
        ActorRef<InferenceGateActor.Command> gate
    ) {

        return Behaviors.setup(context ->
            Behaviors.withTimers(timers ->
                new BenchmarkCoordinatorActor(
                    context,
                    timers,
                    pythonClient,
                    repository,
                    gate
                )
            )
        );
    }

    private BenchmarkCoordinatorActor(
        ActorContext<Command> context,
        TimerScheduler<Command> timers,
        PythonBenchmarkClient pythonClient,
        BenchmarkRepository repository,
        ActorRef<InferenceGateActor.Command> gate
    ) {

        super(context);
        this.timers = timers;
        this.gate = gate;
        this.gateAdapter = context.messageAdapter(
            InferenceGateActor.Response.class, GateReply::new
        );
        var benchmarkConfig = context.getSystem().settings().config()
            .getConfig("omniai.benchmark");
        this.maxRetries = benchmarkConfig.getInt("max-retries");
        this.retryBackoff = benchmarkConfig.getDuration("retry-backoff");
        this.pythonClient = pythonClient;
        this.repository = repository;
        // Recover durable history before accepting commands.
        try {
            for (BenchmarkExperiment saved : repository.findAll()) {
                if ("running".equals(saved.status()) || "pending".equals(saved.status())) {
                    int count = saved.runs().size();
                    int total = saved.config().totalRuns();
                    long elapsed = saved.progress() == null ? 0L : saved.progress().elapsedMs();
                    BenchmarkProgress progress = new BenchmarkProgress(
                        saved.id(), "failed", total, count, null, null, null,
                        total == 0 ? 0.0 : count * 100.0 / total, elapsed);
                    saved = new BenchmarkExperiment(saved.id(), saved.config(), "failed",
                        saved.runs(), BenchmarkMetricsAggregator.generateSummaries(
                            saved.runs(), saved.config().quantizations(), Map.of()),
                        progress, saved.createdAt(), Instant.now().toString(), elapsed,
                        "Benchmark interrupted by backend restart");
                    repository.saveExperiment(saved);
                }
                experiments.put(saved.id(), saved);
            }
        } catch (Exception error) {
            throw new IllegalStateException("Cannot recover benchmark history", error);
        }
        // Stateless worker: restart with backoff if it ever crashes
        worker = context.spawn(
            Behaviors.supervise(BenchmarkWorkerActor.create(pythonClient))
                .onFailure(SupervisorStrategy.restartWithBackoff(
                    Duration.ofMillis(200), Duration.ofSeconds(5), 0.2
                )),
            "benchmark-worker"
        );

        workerAdapter = context.messageAdapter(
            BenchmarkWorkerActor.Result.class,
            WorkerResult::new
        );

        context.getLog().info(
            "Benchmark Coordinator Actor initialized"
        );
    }

    @Override
    public Receive<Command> createReceive() {

        return newReceiveBuilder()

            .onMessage(
                StartBenchmark.class,
                this::onStart
            )

            .onMessage(
                GetBenchmark.class,
                this::onGet
            )

            .onMessage(
                ListBenchmarks.class,
                this::onList
            )

            .onMessage(
                CancelBenchmark.class,
                this::onCancel
            )

            .onMessage(
                DeleteBenchmark.class,
                this::onDelete
            )

            .onMessage(
                WorkerResult.class,
                this::onWorkerResult
            )
            .onMessage(
            ModelSizesLoaded.class,
            this::onModelSizesLoaded
            )
            .onMessage(
                GateReply.class,
                this::onGateReply
            )
            .onMessage(
                AcquireLease.class,
                this::onAcquireLease
            )

            .build();
    }

    // Start a benchmark experiment
    private Behavior<Command> onStart(
        StartBenchmark message
    ) {

        if (activeBenchmarkId != null) {

            message.replyTo().tell(
                new BenchmarkReply(
                    false,
                    null,
                    "Another benchmark is already running"
                )
            );

            return this;
        }

        BenchmarkConfig config = message.config();

        String validationError = validateConfig(config);

        if (validationError != null) {

            message.replyTo().tell(
                new BenchmarkReply(
                    false,
                    null,
                    validationError
                )
            );

            return this;
        }

        // Create immutable configuration snapshot
        config = new BenchmarkConfig(
            config.name().trim(),
            List.copyOf(config.quantizations()),
            config.prompts().stream()
                .map(String::trim)
                .toList(),
            config.repetitions(),
            config.warmupRuns(),
            config.temperature(),
            config.maxTokens()
        );

        activeBenchmarkId = UUID.randomUUID().toString();

        startTime = System.nanoTime();

        cancellationRequested = false;

        pendingRuns.clear();

        // Build complete sequential execution plan
        buildExecutionPlan(config);

        BenchmarkProgress progress =
            new BenchmarkProgress(
                activeBenchmarkId,
                "running",
                config.totalRuns(),
                0,
                null,
                null,
                null,
                0.0,
                0L
            );

        BenchmarkExperiment experiment =
            new BenchmarkExperiment(
                activeBenchmarkId,
                config,
                "running",
                List.of(),
                List.of(),
                progress,
                Instant.now().toString(),
                null,
                null,
                null
            );

        try {
            repository.saveExperiment(experiment);
        } catch (Exception error) {
            getContext().getLog().error("Cannot save new benchmark", error);
            pendingRuns.clear();
            activeBenchmarkId = null;
            message.replyTo().tell(new BenchmarkReply(false, null, "Database save failed"));
            return this;
        }
        experiments.put(activeBenchmarkId, experiment);

        message.replyTo().tell(
            new BenchmarkReply(
                true,
                experiment,
                null
            )
        );

        // Reset model metadata for the new experiment
        modelSizes = Map.of();

        String benchmarkId = activeBenchmarkId;

        // Retrieve model sizes asynchronously
        getContext().pipeToSelf(
            pythonClient.getModelSizes(),
            (sizes, error) -> new ModelSizesLoaded(
                benchmarkId,
                sizes,
                error
            )
        );

        return this;
    }

        private Behavior<Command> onModelSizesLoaded(
        ModelSizesLoaded message
    ) {

        // Ignore responses belonging to older experiments
        if (!message.benchmarkId().equals(activeBenchmarkId)) {
            return this;
        }

        if (message.error() != null) {

            getContext().getLog().warn(
                "Unable to retrieve model sizes",
                message.error()
            );

            modelSizes = Map.of();

        } else {

            modelSizes = message.sizes() == null
                ? Map.of()
                : Map.copyOf(message.sizes());
        }

        // Begin sequential benchmark execution
        executeNextRun();

        return this;
    }

    // Generate warm-up and measured inference requests
    private void buildExecutionPlan(
        BenchmarkConfig config
    ) {

        for (Quantization quantization :
            config.quantizations()) {

            // Warm up each model before measurement
            for (
                int i = 1;
                i <= config.warmupRuns();
                i++
            ) {

                pendingRuns.add(
                    new BenchmarkRunRequest(
                        quantization,
                        config.prompts().getFirst(),
                        i,
                        true,
                        config.temperature(),
                        config.maxTokens()
                    )
                );
            }

            // Execute every prompt for each repetition
            for (String prompt : config.prompts()) {

                for (
                    int i = 1;
                    i <= config.repetitions();
                    i++
                ) {

                    pendingRuns.add(
                        new BenchmarkRunRequest(
                            quantization,
                            prompt,
                            i,
                            false,
                            config.temperature(),
                            config.maxTokens()
                        )
                    );
                }
            }
        }
    }

    // Dispatch exactly one request at a time
    private void executeNextRun() {

        if (cancellationRequested) {

            finishBenchmark("cancelled");

            return;
        }

        if (pendingRuns.isEmpty()) {

            finishBenchmark("completed");

            return;
        }

        currentRun = pendingRuns.poll();
        currentAttempt = 0;

        BenchmarkExperiment experiment =
            experiments.get(activeBenchmarkId);

        updateProgress(experiment, "running");

        if (!persistActive()) {
            return;
        }

        requestLease();
    }

    // Each run needs exclusive access to the model: no chat traffic may
    // overlap it, otherwise latency and throughput would be skewed
    private void requestLease() {
        currentLeaseId = UUID.randomUUID().toString();
        leaseHeld = false;
        gate.tell(new InferenceGateActor.Acquire(
            currentLeaseId, "benchmark", true, gateAdapter
        ));
    }

    private void releaseLease() {
        if (currentLeaseId != null) {
            gate.tell(new InferenceGateActor.Release(currentLeaseId));
        }
        currentLeaseId = null;
        leaseHeld = false;
    }

    private Behavior<Command> onGateReply(GateReply message) {

        var response = message.response();

        if (activeBenchmarkId == null
            || !response.leaseId().equals(currentLeaseId)) {
            // Stale lease (cancelled or finished benchmark): hand it back
            if (response instanceof InferenceGateActor.Granted) {
                gate.tell(new InferenceGateActor.Release(response.leaseId()));
            }
            return this;
        }

        if (response instanceof InferenceGateActor.Rejected rejected) {
            // Gate busy: keep the benchmark alive and ask again shortly
            getContext().getLog().info(
                "Benchmark {} waiting for gate: {}",
                activeBenchmarkId, rejected.reason()
            );
            currentLeaseId = null;
            timers.startSingleTimer(
                "acquire", new AcquireLease(activeBenchmarkId), retryBackoff
            );
            return this;
        }

        if (cancellationRequested) {
            releaseLease();
            currentRun = null;
            finishBenchmark("cancelled");
            return this;
        }

        leaseHeld = true;
        worker.tell(
            new BenchmarkWorkerActor.ExecuteRun(
                activeBenchmarkId,
                currentRun,
                workerAdapter
            )
        );
        return this;
    }

    private Behavior<Command> onAcquireLease(AcquireLease message) {
        if (!message.benchmarkId().equals(activeBenchmarkId) || currentRun == null) {
            return this;
        }
        if (cancellationRequested) {
            currentRun = null;
            finishBenchmark("cancelled");
            return this;
        }
        requestLease();
        return this;
    }

    // Receive completed inference result
    private Behavior<Command> onWorkerResult(
        WorkerResult message
    ) {

        if (activeBenchmarkId == null) {
            return this;
        }

        BenchmarkRun run;

        if (
            message.result() instanceof
                BenchmarkWorkerActor.RunSucceeded success
        ) {

            if (!activeBenchmarkId.equals(
                success.benchmarkId()
            )) {
                return this;
            }

            run = success.run();

            releaseLease();

        } else if (
            message.result() instanceof
                BenchmarkWorkerActor.RunFailed failure
        ) {

            if (!activeBenchmarkId.equals(
                failure.benchmarkId()
            )) {
                return this;
            }

            releaseLease();

            // Transient failure: retry the same run after a backoff
            if (currentAttempt < maxRetries && !cancellationRequested) {
                currentAttempt++;
                getContext().getLog().warn(
                    "Benchmark run failed ({}); retry {}/{} in {}",
                    failure.error(), currentAttempt, maxRetries, retryBackoff
                );
                timers.startSingleTimer(
                    "acquire", new AcquireLease(activeBenchmarkId), retryBackoff
                );
                return this;
            }

            BenchmarkRunRequest request =
                failure.request();

            run = new BenchmarkRun(
                UUID.randomUUID().toString(),
                modelName(request.quantization()),
                request.quantization(),
                request.prompt(),
                "",
                request.repetition(),
                request.isWarmup(),
                null,
                "failed",
                failure.error(),
                Instant.now().toString()
            );

        } else {

            return this;
        }

        BenchmarkExperiment experiment =
            experiments.get(activeBenchmarkId);

        List<BenchmarkRun> runs =
            new ArrayList<>(experiment.runs());

        runs.add(run);

        BenchmarkExperiment updated =
            new BenchmarkExperiment(
                experiment.id(),
                experiment.config(),
                experiment.status(),
                List.copyOf(runs),
                experiment.summaries(),
                experiment.progress(),
                experiment.createdAt(),
                null,
                null,
                null
            );

        experiments.put(
            activeBenchmarkId,
            updated
        );

        currentRun = null;

        // Schedule the next request only after completion
        executeNextRun();

        return this;
    }

    // Update current experiment progress
    private void updateProgress(
        BenchmarkExperiment experiment,
        String status
    ) {

        int completed = experiment.runs().size();

        int total = experiment.config().totalRuns();

        double percentage =
            total == 0
                ? 0.0
                : completed * 100.0 / total;

        BenchmarkProgress progress =
            new BenchmarkProgress(
                experiment.id(),
                status,
                total,
                completed,
                currentRun == null
                    ? null
                    : currentRun.quantization(),
                currentRun == null
                    ? null
                    : currentRun.prompt(),
                currentRun == null
                    ? null
                    : currentRun.isWarmup()
                        ? "warmup"
                        : "measurement",
                percentage,
                elapsedMs()
            );

        experiments.put(
            experiment.id(),
            new BenchmarkExperiment(
                experiment.id(),
                experiment.config(),
                status,
                experiment.runs(),
                experiment.summaries(),
                progress,
                experiment.createdAt(),
                experiment.completedAt(),
                experiment.durationMs(),
                experiment.error()
            )
        );
    }

    // Finalize experiment execution
    private void finishBenchmark(String status) {

        timers.cancel("acquire");
        releaseLease();

        BenchmarkExperiment experiment =
            experiments.get(activeBenchmarkId);

        currentRun = null;

        updateProgress(experiment, status);

        experiment =
            experiments.get(activeBenchmarkId);

        BenchmarkExperiment completed =
            new BenchmarkExperiment(
                experiment.id(),
                experiment.config(),
                status,
                experiment.runs(),

                // Generate actual performance comparison
                BenchmarkMetricsAggregator.generateSummaries(
                    experiment.runs(),
                    experiment.config().quantizations(),
                    modelSizes
                ),

                experiment.progress(),
                experiment.createdAt(),
                Instant.now().toString(),
                elapsedMs(),
                null
            );

        experiments.put(
            activeBenchmarkId,
            completed
        );

        if (!persistActive()) {
            return;
        }

        getContext().getLog().info(
            "Benchmark {} finished with status {}",
            activeBenchmarkId,
            status
        );

        pendingRuns.clear();

        activeBenchmarkId = null;

        cancellationRequested = false;
    }

    // Runs on the coordinator's dedicated blocking dispatcher.
    // Never schedule another inference after a failed checkpoint.
    private boolean persistActive() {
        BenchmarkExperiment snapshot = experiments.get(activeBenchmarkId);
        try {
            repository.saveExperiment(snapshot);
            return true;
        } catch (Exception error) {
            getContext().getLog().error("Benchmark checkpoint failed", error);
            timers.cancel("acquire");
            releaseLease();
            currentRun = null;
            updateProgress(snapshot, "failed");
            BenchmarkExperiment failed = experiments.get(activeBenchmarkId);
            failed = new BenchmarkExperiment(failed.id(), failed.config(), "failed",
                failed.runs(), BenchmarkMetricsAggregator.generateSummaries(
                    failed.runs(), failed.config().quantizations(), modelSizes),
                failed.progress(), failed.createdAt(), Instant.now().toString(),
                elapsedMs(), "Database checkpoint failed; latest results may not be durable");
            experiments.put(failed.id(), failed);
            try {
                repository.saveExperiment(failed);
            } catch (Exception retryError) {
                getContext().getLog().error("Failed to persist failure status", retryError);
            }
            pendingRuns.clear();
            activeBenchmarkId = null;
            cancellationRequested = false;
            return false;
        }
    }

    // Retrieve one experiment
    private Behavior<Command> onGet(
        GetBenchmark message
    ) {

        BenchmarkExperiment experiment =
            experiments.get(message.benchmarkId());

        if (experiment != null &&
            message.benchmarkId().equals(
                activeBenchmarkId
            )) {

            updateProgress(experiment, "running");

            experiment =
                experiments.get(message.benchmarkId());
        }

        message.replyTo().tell(
            new BenchmarkReply(
                experiment != null,
                experiment,
                experiment == null
                    ? "Benchmark not found"
                    : null
            )
        );

        return this;
    }

    // Retrieve experiment history
    private Behavior<Command> onList(
        ListBenchmarks message
    ) {

        if (activeBenchmarkId != null) {

            updateProgress(
                experiments.get(activeBenchmarkId),
                "running"
            );
        }

        message.replyTo().tell(
            List.copyOf(experiments.values())
        );

        return this;
    }

    // Cancel remaining scheduled runs
    private Behavior<Command> onCancel(
        CancelBenchmark message
    ) {

        if (!message.benchmarkId().equals(
            activeBenchmarkId
        )) {

            message.replyTo().tell(
                new BenchmarkReply(
                    false,
                    null,
                    "Benchmark is not running"
                )
            );

            return this;
        }

        cancellationRequested = true;

        message.replyTo().tell(
            new BenchmarkReply(
                true,
                experiments.get(activeBenchmarkId),
                null
            )
        );

        return this;
    }

    // Delete completed or cancelled experiment
    private Behavior<Command> onDelete(
        DeleteBenchmark message
    ) {

        if (message.benchmarkId().equals(
            activeBenchmarkId
        )) {

            message.replyTo().tell(
                new BenchmarkReply(
                    false,
                    null,
                    "Cannot delete a running benchmark"
                )
            );

            return this;
        }

        BenchmarkExperiment removed = experiments.get(message.benchmarkId());
        if (removed != null) {
            try {
                if (!repository.deleteExperiment(message.benchmarkId())) {
                    message.replyTo().tell(new BenchmarkReply(false, null, "Database record not found"));
                    return this;
                }
                experiments.remove(message.benchmarkId());
            } catch (Exception error) {
                getContext().getLog().error("Cannot delete benchmark", error);
                message.replyTo().tell(new BenchmarkReply(false, null, "Database deletion failed"));
                return this;
            }
        }

        message.replyTo().tell(
            new BenchmarkReply(
                removed != null,
                removed,
                removed == null
                    ? "Benchmark not found"
                    : null
            )
        );

        return this;
    }

    // Validate configuration before scheduling
    private String validateConfig(
        BenchmarkConfig config
    ) {

        if (config == null) {
            return "Configuration is required";
        }

        if (
            config.name() == null ||
            config.name().isBlank() ||
            config.name().length() > 200
        ) {
            return "Invalid benchmark name";
        }

        if (
            config.quantizations() == null ||
            config.quantizations().isEmpty() ||
            config.quantizations().size() > 3 ||
            config.quantizations().stream()
                .anyMatch(Objects::isNull)
        ) {
            return "Invalid quantization selection";
        }

        if (
            new HashSet<>(config.quantizations()).size()
                != config.quantizations().size()
        ) {
            return "Duplicate quantizations";
        }

        if (
            config.prompts() == null ||
            config.prompts().isEmpty() ||
            config.prompts().size() > 10 ||
            config.prompts().stream().anyMatch(
                prompt -> prompt == null ||
                    prompt.isBlank()
            )
        ) {
            return "Invalid benchmark prompts";
        }

        if (
            config.repetitions() < 1 ||
            config.repetitions() > 10
        ) {
            return "Repetitions must be between 1 and 10";
        }

        if (
            config.warmupRuns() < 0 ||
            config.warmupRuns() > 5
        ) {
            return "Warm-up runs must be between 0 and 5";
        }

        if (
            !Double.isFinite(config.temperature()) ||
            config.temperature() < 0 ||
            config.temperature() > 1
        ) {
            return "Temperature must be between 0 and 1";
        }

        if (
            config.maxTokens() < 1 ||
            config.maxTokens() > 4096
        ) {
            return "Invalid maximum token count";
        }

        return null;
    }

    private long elapsedMs() {

        return (System.nanoTime() - startTime)
            / 1_000_000;
    }

    private String modelName(
        Quantization quantization
    ) {

        return switch (quantization) {

            case FP16 ->
                "qwen2.5:1.5b-instruct-fp16";

            case INT8 ->
                "qwen2.5:1.5b-instruct-q8_0";

            case INT4 ->
                "qwen2.5:1.5b";
        };
    }
}