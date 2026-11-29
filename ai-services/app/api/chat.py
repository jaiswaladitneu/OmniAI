import httpx

from fastapi import APIRouter, HTTPException

from app.models.chat import (
    ChatRequest,
    ChatResponse
)

from app.services.inference_service import (
    inference_service
)

from app.core.config import MODEL_REGISTRY


router = APIRouter(
    prefix="/api/v1",
    tags=["Conversation"]
)


@router.post(
    "/chat",
    response_model=ChatResponse
)
async def chat(request: ChatRequest):

    try:
        return await inference_service.generate_response(
            request
        )

    except httpx.TimeoutException:
        raise HTTPException(
            status_code=504,
            detail="Model inference timed out."
        )

    except httpx.ConnectError:
        raise HTTPException(
            status_code=503,
            detail="Unable to connect to Ollama."
        )

    except httpx.HTTPStatusError as error:
        raise HTTPException(
            status_code=502,
            detail=(
                "Ollama returned an error: "
                f"{error.response.status_code}"
            )
        )


@router.get("/models")
async def get_models():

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