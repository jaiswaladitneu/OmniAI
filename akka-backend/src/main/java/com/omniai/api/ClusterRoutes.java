package com.omniai.api;
import akka.http.javadsl.model.StatusCodes;
import akka.actor.typed.ActorSystem;
import akka.cluster.Member;
import akka.cluster.typed.Cluster;

import akka.http.javadsl.server.AllDirectives;
import akka.http.javadsl.server.Route;
import akka.http.javadsl.marshallers.jackson.Jackson;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class ClusterRoutes extends AllDirectives {

    private final ActorSystem<?> system;
    private final Cluster cluster;

    public ClusterRoutes(ActorSystem<?> system) {
        this.system = system;
        this.cluster = Cluster.get(system);
    }

    public Route routes() {

        return pathPrefix("api", () ->
            pathPrefix("v1", () ->
                path("cluster", () ->
                    get(this::handleCluster)
                )
            )
        );
    }

    private Route handleCluster() {

        var state = cluster.state();

        List<Map<String, Object>> members =
            new ArrayList<>();

        int reachableNodes = 0;
        int unreachableNodes = 0;

        for (Member member : state.getMembers()) {

            boolean reachable =
                !state.getUnreachable().contains(member);

            if (reachable) {
                reachableNodes++;
            } else {
                unreachableNodes++;
            }

            Map<String, Object> node =
                new LinkedHashMap<>();

            node.put(
                "address",
                member.address().toString()
            );

            node.put(
                "status",
                member.status().toString()
            );

            node.put("reachable", reachable);

            node.put(
                "roles",
                member.getRoles()
            );

            node.put(
                "self",
                member.uniqueAddress().equals(
                    cluster.selfMember().uniqueAddress()
                )
            );

            members.add(node);
        }

        Map<String, Object> response =
            new LinkedHashMap<>();

        response.put(
            "clusterName",
            system.name()
        );

        response.put(
            "selfAddress",
            cluster.selfMember().address().toString()
        );

        response.put(
            "selfStatus",
            cluster.selfMember().status().toString()
        );

        response.put(
            "leader",
            state.getLeader() == null
                ? null
                : state.getLeader().toString()
        );

        response.put("totalNodes", members.size());
        response.put("reachableNodes", reachableNodes);
        response.put("unreachableNodes", unreachableNodes);
        response.put("members", members);

        return complete(
            StatusCodes.OK,
            response,
            Jackson.marshaller()
        );
            }
}