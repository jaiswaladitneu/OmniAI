import logging

import httpx

from fastapi import APIRouter, HTTPException

from app.models.benchmark import (
    BenchmarkRunRequest,
    BenchmarkRun,
)

from app.services.benchmark_service import benchmark_service


logger = logging.getLogger(__name__)


router = APIRouter(
    prefix="/api/v1/benchmarks",
    tags=["Benchmarks"],
)


# Execute a single benchmark inference run
@router.post(
    "/run",
    response_model=BenchmarkRun,
)
async def execute_benchmark_run(
    request: BenchmarkRunRequest,
):

    return await benchmark_service.execute_run(request)


# Retrieve actual model storage sizes
@router.get("/model-sizes")
async def get_model_sizes():

    try:

        model_sizes = await benchmark_service.get_model_sizes()

        return {
            "unit": "MB",
            "modelSizes": model_sizes,
        }

    except httpx.TimeoutException:

        raise HTTPException(
            status_code=504,
            detail="Ollama request timed out",
        )

    except httpx.HTTPError:

        logger.exception("Unable to retrieve model sizes")

        raise HTTPException(
            status_code=502,
            detail="Unable to retrieve model sizes from Ollama",
        )