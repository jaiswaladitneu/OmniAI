# Import time to measure inference performance
import time

# Import UUID to generate unique response IDs
import uuid

# Import AsyncIterator for asynchronous streaming
from typing import AsyncIterator

# Import datetime to generate response timestamps
from datetime import datetime, timezone

# Import the mapping between quantization and model names
from app.core.config import MODEL_REGISTRY

# Import request and response data models
from app.models.chat import (
    ChatRequest,
    ChatResponse,
    ChatMessage
)

# Import the service responsible for communicating with Ollama
from app.services.ollama_service import ollama_service

# Import the utility function for calculating inference metrics
from app.utils.metrics import calculate_metrics


# Define the inference service
class InferenceService:

    # Existing non-streaming inference method
    async def generate_response(
        self,
        request: ChatRequest
    ) -> ChatResponse:

        # Select the model based on quantization
        model = MODEL_REGISTRY[request.quantization]

        # Convert Pydantic message objects into dictionaries
        messages = [
            message.model_dump()
            for message in request.messages
        ]

        # Record the inference start time
        start_time = time.perf_counter()

        # Wait for the complete response from Ollama
        response = await ollama_service.chat(
            model=model,
            messages=messages,
            temperature=request.temperature,
            max_tokens=request.max_tokens
        )

        # Calculate total latency in milliseconds
        latency_ms = (
            time.perf_counter() - start_time
        ) * 1000

        # Calculate inference performance metrics
        metrics = calculate_metrics(
            response,
            latency_ms
        )

        # Construct the final response
        return ChatResponse(

            # Generate a unique response ID
            id=str(uuid.uuid4()),

            # Include the selected model
            model=model,

            # Include the selected quantization
            quantization=request.quantization,

            # Construct the assistant message
            message=ChatMessage(
                role="assistant",
                content=response["message"]["content"]
            ),

            # Include inference metrics
            metrics=metrics,

            # Record the response creation time in UTC
            created_at=datetime.now(
                timezone.utc
            ).isoformat()
        )

    # New streaming inference method
    async def generate_streaming_response(
        self,
        request: ChatRequest
    ) -> AsyncIterator[dict]:

        # Select the model based on quantization
        model = MODEL_REGISTRY[request.quantization]

        # Generate a unique ID for the streaming response
        response_id = str(uuid.uuid4())

        # Convert conversation history into dictionaries
        messages = [
            message.model_dump()
            for message in request.messages
        ]

        # Record when inference begins
        start_time = time.perf_counter()

        # Initialize Time to First Token
        ttft_ms = None

        # Store the time when the first content arrives
        first_token_time = None

        # Store the time when the last content arrives
        last_token_time = None

        # Store generated text chunks
        content_parts = []

        # Receive response chunks from Ollama asynchronously
        async for chunk in ollama_service.stream_chat(
            model=model,
            messages=messages,
            temperature=request.temperature,
            max_tokens=request.max_tokens
        ):

            # Extract generated text from the current chunk
            content = chunk.get("message", {}).get(
                "content", ""
            )

            # Process chunks containing generated text
            if content:

                # Record the arrival time of this chunk
                current_time = time.perf_counter()

                # Check whether this is the first content chunk
                if first_token_time is None:

                    # Record when the first content arrives
                    first_token_time = current_time

                    # Calculate Time to First Token
                    ttft_ms = (
                        first_token_time - start_time
                    ) * 1000

                # Update the last content arrival time
                last_token_time = current_time

                # Store the generated content
                content_parts.append(content)

                # Immediately forward the current chunk
                yield {
                    "type": "token",
                    "id": response_id,
                    "content": content,
                    "ttft_ms": ttft_ms
                }

            # Check whether Ollama has finished generation
            if chunk.get("done", False):

                # Calculate total inference latency
                latency_ms = (
                    time.perf_counter() - start_time
                ) * 1000

                # Calculate metrics from Ollama's final chunk
                metrics = calculate_metrics(
                    chunk,
                    latency_ms
                )

                # Convert the metrics object into a dictionary
                metrics_data = metrics.model_dump()

                # Add the measured Time to First Token
                metrics_data["ttft_ms"] = ttft_ms

                # Retrieve the number of generated tokens
                completion_tokens = chunk.get(
                    "eval_count", 0
                )

                # Initialize Time Per Output Token
                tpot_ms = None

                # Calculate estimated TPOT when enough data exists
                if (
                    completion_tokens > 1
                    and first_token_time is not None
                    and last_token_time is not None
                ):

                    # Calculate average time per subsequent token
                    tpot_ms = (
                        (last_token_time - first_token_time)
                        * 1000
                    ) / (completion_tokens - 1)

                # Add estimated TPOT to the metrics
                metrics_data["tpot_ms"] = tpot_ms

                # Combine all generated chunks into one response
                full_response = "".join(content_parts)

                # Send the final response and performance metrics
                yield {
                    "type": "done",
                    "id": response_id,
                    "model": model,
                    "quantization": request.quantization,
                    "message": {
                        "role": "assistant",
                        "content": full_response
                    },
                    "metrics": metrics_data,
                    "created_at": datetime.now(
                        timezone.utc
                    ).isoformat()
                }

                # Finish the streaming function
                return

        # Report an incomplete stream instead of silent success
        raise RuntimeError(
            "Ollama stream ended before completion"
        )


# Create a reusable inference service instance
inference_service = InferenceService()