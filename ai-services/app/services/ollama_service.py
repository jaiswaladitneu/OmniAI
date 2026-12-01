# Import JSON library to convert JSON strings into Python dictionaries
import json

# Import HTTPX to send asynchronous HTTP requests to Ollama
import httpx

# Import AsyncIterator to define the return type of streaming functions
from typing import AsyncIterator

# Import centralized application configuration
from app.core.config import settings


# Define a service class responsible for communicating with Ollama
class OllamaService:

    # Constructor: runs when an object of OllamaService is created
    def __init__(self):

        # Store the Ollama server URL (http://localhost:11434)
        self.base_url = settings.OLLAMA_BASE_URL

        # Store the configured HTTP timeout (180 seconds)
        self.timeout = settings.OLLAMA_TIMEOUT

    # Check whether the Ollama server is accessible
    async def health_check(self):

        # Create an asynchronous HTTP client with a 10-second timeout
        async with httpx.AsyncClient(
            timeout=10
        ) as client:

            # Send a GET request to retrieve installed models
            response = await client.get(
                f"{self.base_url}/api/tags"
            )

            # Raise an exception if the HTTP request fails
            response.raise_for_status()

            # Convert the JSON response into a Python dictionary
            return response.json()

    # Generate a complete response without streaming
    async def chat(
        self,

        # Name of the model to execute
        model: str,

        # Conversation history containing roles and messages
        messages: list[dict],

        # Controls the randomness of generated responses
        temperature: float,

        # Maximum number of tokens to generate
        max_tokens: int
    ):

        # Prepare the request body to send to Ollama
        payload = {

            # Specify which model Ollama should execute
            "model": model,

            # Provide the conversation history
            "messages": messages,

            # Wait until the complete response is generated
            "stream": False,

            # Define model inference configuration
            "options": {

                # Set the randomness of token sampling
                "temperature": temperature,

                # Set the maximum number of generated tokens
                "num_predict": max_tokens,

                # Configure the model's context window
                "num_ctx": 4096
            }
        }

        # Create an asynchronous HTTP client
        async with httpx.AsyncClient(
            timeout=self.timeout
        ) as client:

            # Send a POST request to Ollama's chat endpoint
            response = await client.post(

                # Construct the complete API URL
                f"{self.base_url}/api/chat",

                # Convert the payload into JSON and send it
                json=payload
            )

            # Raise an exception if Ollama returns an HTTP error
            response.raise_for_status()

            # Return the complete generated response as a dictionary
            return response.json()

    # Generate and receive responses progressively
    async def stream_chat(
        self,

        # Name of the model to execute
        model: str,

        # Conversation history
        messages: list[dict],

        # Controls generation randomness
        temperature: float,

        # Maximum number of output tokens
        max_tokens: int

    # This function asynchronously yields dictionaries
    ) -> AsyncIterator[dict]:

        # Prepare the streaming request body
        payload = {

            # Specify the selected model
            "model": model,

            # Provide the conversation history
            "messages": messages,

            # Enable streaming to receive partial responses
            "stream": True,

            # Configure inference parameters
            "options": {

                # Control token sampling randomness
                "temperature": temperature,

                # Limit the number of generated tokens
                "num_predict": max_tokens,

                # Configure the context window
                "num_ctx": 4096
            }
        }

        # Create an asynchronous HTTP client
        async with httpx.AsyncClient(
            timeout=self.timeout
        ) as client:

            # Open a streaming HTTP connection with Ollama
            async with client.stream(

                # Specify the HTTP request method
                "POST",

                # Specify the Ollama chat endpoint
                f"{self.base_url}/api/chat",

                # Send the inference configuration as JSON
                json=payload

            ) as response:

                # Check whether the HTTP request was successful
                response.raise_for_status()

                # Read each incoming line asynchronously
                # Ollama sends newline-delimited JSON objects
                async for line in response.aiter_lines():

                    # Check whether the received line is empty
                    if not line.strip():

                        # Skip empty lines and continue reading
                        continue

                    # Convert the JSON string into a Python dictionary
                    chunk = json.loads(line)

                    # Check whether Ollama reported an inference error
                    if "error" in chunk:

                        # Raise an exception containing the error message
                        raise RuntimeError(chunk["error"])

                    # Return the current chunk to the caller
                    # without waiting for the complete response
                    yield chunk


# Create a reusable instance of the OllamaService class
ollama_service = OllamaService()