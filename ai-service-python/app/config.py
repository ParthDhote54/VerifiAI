from os import environ
from typing import Literal

from pydantic import BaseModel, Field, SecretStr, model_validator


class Settings(BaseModel):
    database_url: SecretStr
    service_token: SecretStr
    preference_provider: Literal["demo", "openai"] = "demo"
    embedding_provider: Literal["demo", "local", "openai"] = "demo"
    openai_api_key: SecretStr | None = None
    openai_model: str = "gpt-4.1-mini-2025-04-14"
    embedding_model: str = "text-embedding-3-small"
    embedding_dimension: int = Field(default=384, ge=32, le=1536)
    local_model: str = "BAAI/bge-small-en-v1.5"
    provider_timeout: float = Field(default=10, gt=0, le=30)
    semantic_min_similarity: float | None = Field(default=None, ge=-1, le=1)
    retrieval_weight: float = Field(default=0.65, ge=0, le=1)
    skill_weight: float = Field(default=0.15, ge=0, le=1)
    preference_weight: float = Field(default=0.15, ge=0, le=1)
    freshness_weight: float = Field(default=0.05, ge=0, le=1)

    @model_validator(mode="after")
    def credentials(self):
        if len(self.service_token.get_secret_value()) < 24:
            raise ValueError("Service token must contain at least 24 characters")
        if self.preference_provider == "openai" or self.embedding_provider == "openai":
            if self.openai_api_key is None or not self.openai_api_key.get_secret_value().strip():
                raise ValueError("OpenAI mode requires OPENAI_API_KEY")
        if abs(sum(self.weights) - 1) > 1e-8:
            raise ValueError("Ranking weights must sum to 1")
        return self

    @property
    def weights(self):
        return self.retrieval_weight, self.skill_weight, self.preference_weight, self.freshness_weight

    @classmethod
    def from_env(cls):
        fields = {name: environ[f"VERIFIAI_{name.upper()}"] for name in cls.model_fields if f"VERIFIAI_{name.upper()}" in environ}
        if "OPENAI_API_KEY" in environ:
            fields["openai_api_key"] = environ["OPENAI_API_KEY"]
        return cls.model_validate(fields)
