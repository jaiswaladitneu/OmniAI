package com.omniai.api;

import akka.http.javadsl.model.ContentTypes;
import akka.http.javadsl.model.HttpEntities;
import akka.http.javadsl.model.StatusCodes;

import akka.http.javadsl.server.AllDirectives;
import akka.http.javadsl.server.Route;

public class HealthRoutes extends AllDirectives {

    public Route routes() {

        return path("health", () ->
            get(() ->
                complete(
                    StatusCodes.OK,
                    HttpEntities.create(
                        ContentTypes.APPLICATION_JSON,
                        """
                        {
                          "status": "healthy",
                          "service": "OmniAI Akka Backend"
                        }
                        """
                    )
                )
            )
        );
    }
}