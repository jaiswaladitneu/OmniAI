package com.omniai;

import akka.actor.typed.ActorRef;
import akka.actor.typed.ActorSystem;
import akka.actor.typed.javadsl.Behaviors;
import akka.actor.typed.DispatcherSelector;
import akka.cluster.typed.Cluster;
import akka.cluster.typed.ClusterSingleton;
import akka.cluster.typed.SingletonActor;

import akka.http.javadsl.Http;
import akka.http.javadsl.server.Route;
import akka.http.javadsl.server.Directives;
import akka.http.javadsl.model.StatusCodes;
import akka.http.javadsl.model.headers.RawHeader;

import com.omniai.actors.CoordinatorActor;
import com.omniai.actors.BenchmarkCoordinatorActor;

import com.omniai.api.ChatRoutes;
import com.omniai.api.HealthRoutes;
import com.omniai.api.MetricsRoutes;
import com.omniai.database.DatabaseManager;
import com.omniai.repository.BenchmarkRepository;
import com.omniai.repository.ConversationRepository;
import com.omniai.actors.InferenceGateActor;
import com.omniai.api.CoordinationRoutes;
import akka.actor.typed.SupervisorStrategy;
import java.time.Duration;
import com.omniai.api.ClusterRoutes;
import com.omniai.api.BenchmarkRoutes;

import com.omniai.services.PythonBenchmarkClient;

import java.util.List;

public class Main {

    // Singletons restart with backoff instead of stopping on a crash
    private static <T> akka.actor.typed.Behavior<T> supervised(
        akka.actor.typed.Behavior<T> behavior
    ) {
        return Behaviors.supervise(behavior).onFailure(
            SupervisorStrategy.restartWithBackoff(
                Duration.ofMillis(500), Duration.ofSeconds(10), 0.2
            )
        );
    }

    public static void main(String[] args) {

        // Initialize Akka ActorSystem
        ActorSystem<Void> system =
            ActorSystem.create(
                Behaviors.empty(),
                "OmniAICluster"
            );

        Cluster cluster = Cluster.get(system);

        var config = system.settings().config();

                // Initialize persistent benchmark storage
        DatabaseManager databaseManager = new DatabaseManager(
                config.getString("omniai.database.url")
        );

        try {
            databaseManager.initialize();

            system.log().info(
                    "SQLite database initialized successfully"
            );

        } catch (Exception exception) {

            system.log().error(
                    "Failed to initialize SQLite database",
                    exception
            );

            system.terminate();
            return;
        }

        // Create benchmark repository
        BenchmarkRepository benchmarkRepository =
                new BenchmarkRepository(databaseManager);

        system.log().info(
            "OmniAI Akka ActorSystem started"
        );

        system.log().info(
            "Cluster node address: {}",
            cluster.selfMember().address()
        );

        ClusterSingleton singleton =
            ClusterSingleton.get(system);

        // Conversation storage on its own single-threaded dispatcher
        ConversationRepository conversationRepository =
            new ConversationRepository(
                databaseManager,
                system.dispatchers().lookup(
                    DispatcherSelector.fromConfig(
                        "omniai-conversation-dispatcher"
                    )
                )
            );

        // Shared lease gate in front of Ollama
        ActorRef<InferenceGateActor.Command> gate =
            singleton.init(
                SingletonActor.of(
                    supervised(InferenceGateActor.create()),
                    "omniai-inference-gate"
                )
            );

        // Chat and insight coordinator
        ActorRef<CoordinatorActor.Command> coordinator =
            singleton.init(
                SingletonActor.of(
                    supervised(CoordinatorActor.create(
                        gate,
                        conversationRepository
                    )),
                    "omniai-coordinator"
                )
            );

        // Initialize Python benchmark client
        PythonBenchmarkClient benchmarkClient =
            new PythonBenchmarkClient(
                config.getString("omniai.python.base-url"),
                config.getInt("omniai.python.timeout-seconds")
            );

        // Initialize benchmark coordinator as a cluster singleton
        ActorRef<BenchmarkCoordinatorActor.Command>
            benchmarkCoordinator =
                singleton.init(
                    SingletonActor.of(
                        // On restart it recovers history from SQLite
                        supervised(BenchmarkCoordinatorActor.create(
                            benchmarkClient,
                            benchmarkRepository,
                            gate
                        )),
                        "omniai-benchmark-coordinator"
                    )
                    // Run blocking SQLite calls on the dedicated
                    // dispatcher instead of Akka's default one
                    .withProps(
                        DispatcherSelector.fromConfig(
                            "omniai-database-dispatcher"
                        )
                    )
                );

        // Existing REST routes
        ChatRoutes chatRoutes =
            new ChatRoutes(system, coordinator);

        HealthRoutes healthRoutes =
            new HealthRoutes();

        MetricsRoutes metricsRoutes =
            new MetricsRoutes(system, coordinator);

        ClusterRoutes clusterRoutes =
            new ClusterRoutes(system);

        CoordinationRoutes coordinationRoutes =
            new CoordinationRoutes(
                system, coordinator, gate, benchmarkCoordinator
            );

        // New benchmark REST routes
        BenchmarkRoutes benchmarkRoutes =
            new BenchmarkRoutes(
                system,
                benchmarkCoordinator
            );

        // Register all REST APIs
        Route apiRoutes = Directives.concat(
            healthRoutes.routes(),
            chatRoutes.routes(),
            metricsRoutes.routes(),
            clusterRoutes.routes(),
            coordinationRoutes.routes(),
            new com.omniai.api.InsightRoutes(system, coordinator).routes(),
            benchmarkRoutes.routes()
        );

        // CORS for the React dev server: the page may be opened as
        // localhost or 127.0.0.1, so echo back whichever origin is allowed
        java.util.Set<String> allowedOrigins = java.util.Set.of(
            "http://localhost:5173",
            "http://127.0.0.1:5173"
        );

        Route routes = Directives.optionalHeaderValueByName("Origin", origin -> {
            String allowed = origin.filter(allowedOrigins::contains)
                .orElse("http://localhost:5173");

            return Directives.respondWithHeaders(
                List.of(
                    RawHeader.create("Access-Control-Allow-Origin", allowed),
                    RawHeader.create("Vary", "Origin"),
                    RawHeader.create(
                        "Access-Control-Allow-Methods",
                        "GET, POST, DELETE, OPTIONS"
                    ),
                    RawHeader.create(
                        "Access-Control-Allow-Headers",
                        "Content-Type, Authorization"
                    )
                ),
                () -> Directives.concat(
                    Directives.options(
                        () -> Directives.complete(StatusCodes.OK)
                    ),
                    apiRoutes
                )
            );
        });

        String host = config.getString(
            "omniai.http.host"
        );

        int port = config.getInt(
            "omniai.http.port"
        );

        // Start Akka HTTP server
        Http.get(system)
            .newServerAt(host, port)
            .bind(routes)
            .whenComplete((binding, error) -> {

                if (error != null) {

                    system.log().error(
                        "HTTP server failed to start",
                        error
                    );

                    system.terminate();

                } else {

                    system.log().info(
                        "OmniAI HTTP server running at http://{}:{}",
                        host,
                        port
                    );
                }
            });
    }
}