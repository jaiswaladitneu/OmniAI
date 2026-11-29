package com.omniai;
import com.omniai.api.ChatRoutes;
import com.omniai.api.HealthRoutes;
import com.omniai.api.MetricsRoutes; // New import

import akka.actor.typed.ActorRef;
import akka.actor.typed.ActorSystem;
import akka.actor.typed.javadsl.Behaviors;

import akka.cluster.typed.Cluster;
import akka.cluster.typed.ClusterSingleton;
import akka.cluster.typed.SingletonActor;

import akka.http.javadsl.Http;
import akka.http.javadsl.server.Route;
import akka.http.javadsl.server.Directives;

import com.omniai.actors.CoordinatorActor;
import com.omniai.api.ChatRoutes;
import com.omniai.api.HealthRoutes;
import com.omniai.api.ClusterRoutes;

import akka.http.javadsl.model.StatusCodes;
import akka.http.javadsl.model.headers.RawHeader;
import java.util.List;

public class Main {

    public static void main(String[] args) {

        ActorSystem<Void> system =
            ActorSystem.create(
                Behaviors.empty(),
                "OmniAICluster"
            );

        Cluster cluster = Cluster.get(system);

        system.log().info(
            "OmniAI Akka ActorSystem started"
        );

        system.log().info(
            "Cluster node address: {}",
            cluster.selfMember().address()
        );

        ClusterSingleton singleton =
            ClusterSingleton.get(system);

        ActorRef<CoordinatorActor.Command> coordinator =
            singleton.init(
                SingletonActor.of(
                    CoordinatorActor.create(),
                    "omniai-coordinator"
                )
            );

        ChatRoutes chatRoutes =
            new ChatRoutes(system, coordinator);

        HealthRoutes healthRoutes =
            new HealthRoutes();
        
        MetricsRoutes metricsRoutes =
        new MetricsRoutes(system, coordinator);

    ClusterRoutes clusterRoutes =
        new ClusterRoutes(system);

    Route apiRoutes = Directives.concat(
        healthRoutes.routes(),
        chatRoutes.routes(),
        metricsRoutes.routes(),
        clusterRoutes.routes()
    );

        Route routes = Directives.respondWithHeaders(
            List.of(
                RawHeader.create(
                    "Access-Control-Allow-Origin",
                    "http://localhost:5173"
                ),
                RawHeader.create(
                    "Access-Control-Allow-Methods",
                    "GET, POST, OPTIONS"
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

        var config = system.settings().config();

        String host = config.getString(
            "omniai.http.host"
        );

        int port = config.getInt(
            "omniai.http.port"
        );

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