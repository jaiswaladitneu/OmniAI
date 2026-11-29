from pydantic_settings import BaseSettings, SettingsConfigDict


class Settings(BaseSettings):
    APP_NAME: str = "OmniAI AI Services"
    APP_VERSION: str = "1.0.0"

    OLLAMA_BASE_URL: str = "http://localhost:11434"
    OLLAMA_TIMEOUT: int = 180

    DEFAULT_MODEL: str = "qwen2.5:1.5b"
    EMBEDDING_MODEL: str = "nomic-embed-text:latest"

    model_config = SettingsConfigDict(
        env_file=".env",
        extra="ignore"
    )


settings = Settings()

MODEL_REGISTRY = {
    "FP16": "qwen2.5:1.5b-instruct-fp16",
    "INT8": "qwen2.5:1.5b-instruct-q8_0",
    "INT4": "qwen2.5:1.5b"
}