import httpx

from app.core.config import settings


class OllamaService:

    def __init__(self):
        self.base_url = settings.OLLAMA_BASE_URL
        self.timeout = settings.OLLAMA_TIMEOUT

    async def health_check(self):
        async with httpx.AsyncClient(
            timeout=10
        ) as client:

            response = await client.get(
                f"{self.base_url}/api/tags"
            )

            response.raise_for_status()

            return response.json()

    async def chat(
        self,
        model: str,
        messages: list[dict],
        temperature: float,
        max_tokens: int
    ):

        payload = {
            "model": model,
            "messages": messages,
            "stream": False,
            "options": {
                "temperature": temperature,
                "num_predict": max_tokens,
                "num_ctx": 4096
            }
        }

        async with httpx.AsyncClient(
            timeout=self.timeout
        ) as client:

            response = await client.post(
                f"{self.base_url}/api/chat",
                json=payload
            )

            response.raise_for_status()

            return response.json()


ollama_service = OllamaService()