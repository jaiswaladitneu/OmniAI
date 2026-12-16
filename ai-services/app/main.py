import httpx
from fastapi.middleware.cors import CORSMiddleware
from fastapi import FastAPI
from fastapi.responses import JSONResponse

from app.core.config import settings
from app.api.chat import router as chat_router
from app.api.benchmark import router as benchmark_router
from app.services.ollama_service import (
    ollama_service
)


app = FastAPI(
    title=settings.APP_NAME,
    version=settings.APP_VERSION,
    description=(
        "OmniAI inference, conversation, "
        "and intelligent AI services."
    )
)

app.add_middleware(
    CORSMiddleware,
    allow_origins=[
        "http://localhost:5173",
        "http://127.0.0.1:5173"
    ],
    allow_credentials=False,
    allow_methods=["*"],
    allow_headers=["*"]
)

app.include_router(chat_router)
app.include_router(benchmark_router)

@app.get("/")
async def root():

    return {
        "service": settings.APP_NAME,
        "version": settings.APP_VERSION,
        "status": "running"
    }


@app.get("/health")
async def health():

    try:
        response = await ollama_service.health_check()

        return {
            "status": "healthy",
            "ollama": "connected",
            "available_models": len(
                response.get("models", [])
            )
        }

    # Network failure or a reply that is not valid JSON
    except (httpx.HTTPError, ValueError):

        return JSONResponse(
            status_code=503,
            content={
                "status": "degraded",
                "ollama": "disconnected"
            }
        )