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
import com.omniai.api.ClusterRoutes;
import com.omniai.api.BenchmarkRoutes;

import com.omniai.services.PythonBenchmarkClient;

import java.util.List;

public class Main {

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

        // Existing inference coordinator
        ActorRef<CoordinatorActor.Command> coordinator =
            singleton.init(
                SingletonActor.of(
                    CoordinatorActor.create(),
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
                        BenchmarkCoordinatorActor.create(
                            benchmarkClient,
                            benchmarkRepository
                        ),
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
            benchmarkRoutes.routes()
        );

        // Configure CORS for React frontend
        Route routes = Directives.respondWithHeaders(
            List.of(
                RawHeader.create(
                    "Access-Control-Allow-Origin",
                    "http://localhost:5173"
                ),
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