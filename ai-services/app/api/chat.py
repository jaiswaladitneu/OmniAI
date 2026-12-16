# Import JSON to serialize streaming chunks
import json

# Import logging to record backend errors
import logging

# Import HTTPX for handling HTTP-related exceptions
import httpx

# Import FastAPI routing and exception handling
from fastapi import APIRouter, HTTPException

# Import StreamingResponse to send responses progressively
from fastapi.responses import StreamingResponse

# Import chat request and response models
from app.models.chat import (
    ChatRequest,
    ChatResponse
)

# Import the inference service
from app.services.inference_service import (
    inference_service
)

# Import the available model registry
from app.core.config import MODEL_REGISTRY


# Create a logger for this module
logger = logging.getLogger(__name__)


# Create an API router for conversation endpoints
router = APIRouter(
    prefix="/api/v1",
    tags=["Conversation"]
)


# Existing non-streaming chat endpoint
@router.post(
    "/chat",
    response_model=ChatResponse
)
async def chat(request: ChatRequest):

    try:

        # Generate and return the complete response
        return await inference_service.generate_response(
            request
        )

    # Handle inference timeout
    except httpx.TimeoutException:
        raise HTTPException(
            status_code=504,
            detail="Model inference timed out."
        )

    # Handle Ollama connection failure
    except httpx.ConnectError:
        raise HTTPException(
            status_code=503,
            detail="Unable to connect to Ollama."
        )

    # Handle unsuccessful HTTP responses from Ollama
    except httpx.HTTPStatusError as error:
        raise HTTPException(
            status_code=502,
            detail=(
                "Ollama returned an error: "
                f"{error.response.status_code}"
            )
        )

    # Any other transport failure or an unreadable Ollama reply
    except (httpx.HTTPError, ValueError, KeyError):
        logger.exception("Inference failed")
        raise HTTPException(
            status_code=502,
            detail="Inference failed."
        )


# New streaming chat endpoint
@router.post("/chat/stream")
async def stream_chat(request: ChatRequest):

    # Define an asynchronous generator
    async def event_generator():

        try:

            # Receive chunks from the inference service
            async for chunk in (
                inference_service.generate_streaming_response(
                    request
                )
            ):

                # Convert each dictionary into a JSON string
                # Add a newline to separate individual chunks
                yield json.dumps(chunk) + "\n"

        # Handle inference timeout
        except httpx.TimeoutException:

            # Send an error event to the client
            yield json.dumps({
                "type": "error",
                "message": "Model inference timed out."
            }) + "\n"

        # Handle Ollama connection failure
        except httpx.ConnectError:

            yield json.dumps({
                "type": "error",
                "message": "Unable to connect to Ollama."
            }) + "\n"

        # Handle unsuccessful HTTP responses
        except httpx.HTTPStatusError as error:

            yield json.dumps({
                "type": "error",
                "message": (
                    "Ollama returned an error: "
                    f"{error.response.status_code}"
                )
            }) + "\n"

        # Handle unexpected streaming errors
        except Exception:

            # Record the complete exception in backend logs
            logger.exception("Streaming inference failed")

            # Return a safe error message to the client
            yield json.dumps({
                "type": "error",
                "message": "Streaming inference failed."
            }) + "\n"

    # Return a streaming HTTP response
    return StreamingResponse(

        # Supply the asynchronous generator
        event_generator(),

        # Specify newline-delimited JSON format
        media_type="application/x-ndjson",

        # Configure HTTP response headers
        headers={

            # Prevent response caching
            "Cache-Control": "no-cache",

            # Request that compatible reverse proxies
            # do not buffer the response
            "X-Accel-Buffering": "no"
        }
    )


# Endpoint to retrieve available models
@router.get("/models")
async def get_models():

    # Return available quantization levels and model names
    return {
        "models": [
            {
                "quantization": precision,
                "model": model
            }
            for precision, model
            in MODEL_REGISTRY.items()
        ]
    }