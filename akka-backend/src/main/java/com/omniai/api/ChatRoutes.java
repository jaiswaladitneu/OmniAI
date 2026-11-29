package com.omniai.api;

import akka.actor.typed.ActorRef;
import akka.actor.typed.ActorSystem;
import akka.actor.typed.javadsl.AskPattern;

import akka.http.javadsl.model.ContentTypes;
import akka.http.javadsl.model.HttpEntities;
import akka.http.javadsl.model.StatusCodes;

import akka.http.javadsl.server.AllDirectives;
import akka.http.javadsl.server.Route;
import akka.http.javadsl.unmarshalling.Unmarshaller;

import com.omniai.actors.CoordinatorActor;
import com.omniai.actors.InferenceActor;

import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.CompletionStage;

public class ChatRoutes extends AllDirectives {

    private final ActorSystem<?> system;

    private final ActorRef<CoordinatorActor.Command>
            coordinator;

    public ChatRoutes(
            ActorSystem<?> system,
            ActorRef<CoordinatorActor.Command> coordinator
    ) {
        this.system = system;
        this.coordinator = coordinator;
    }

    public Route routes() {

        return pathPrefix("api", () ->
            pathPrefix("v1", () ->
                path("chat", () ->
                    post(() ->
                        entity(
                            Unmarshaller.entityToString(),
                            this::handleChat
                        )
                    )
                )
            )
        );
    }

    private Route handleChat(String requestBody) {

        String requestId = UUID.randomUUID().toString();

        CompletionStage<InferenceActor.Result> result =
            AskPattern.ask(
                coordinator,
                replyTo ->
                    new CoordinatorActor.GenerateResponse(
                        requestId,
                        requestBody,
                        replyTo
                    ),
                Duration.ofSeconds(210),
                system.scheduler()
            );

        return onSuccess(result, response -> {

            if (response instanceof
                InferenceActor.InferenceSuccess success) {

                return complete(
                    StatusCodes.OK,
                    HttpEntities.create(
                        ContentTypes.APPLICATION_JSON,
                        success.responseBody()
                    )
                );
            }

            return complete(
                StatusCodes.BAD_GATEWAY,
                HttpEntities.create(
                    ContentTypes.APPLICATION_JSON,
                    """
                    {
                      "error": "Inference failed"
                    }
                    """
                )
            );
        });
    }
}