import hashlib
import math
import re
from collections import Counter
from functools import cached_property
from itertools import islice
from os import environ
from threading import Lock

import openai

from app.config import Settings
from app.errors import AppError


class Embeddings:
    def __init__(self, settings: Settings):
        self.settings = settings
        self.mode = settings.embedding_provider
        self.dimension = settings.embedding_dimension
        model = {"demo": "hash-token-v1", "local": settings.local_model, "openai": settings.embedding_model}[self.mode]
        self.name = f"{self.mode}:{model}:{self.dimension}:v1"
        self._load_lock = Lock()

    @cached_property
    def _local(self):
        from fastembed import TextEmbedding

        return TextEmbedding(model_name=self.settings.local_model, cache_dir=environ.get("FASTEMBED_CACHE_PATH"), threads=2)

    @cached_property
    def _openai(self):
        return openai.OpenAI(api_key=self.settings.openai_api_key.get_secret_value(),
                             timeout=self.settings.provider_timeout, max_retries=0)

    def generate(self, texts: list[str], *, query: bool = False) -> list[list[float]]:
        try:
            if self.mode == "demo":
                vectors = [self._hashed(text) for text in texts]
            elif self.mode == "openai":
                response = self._openai.embeddings.create(model=self.settings.embedding_model, input=texts, dimensions=self.dimension)
                entries = sorted(response.data, key=lambda entry: entry.index)
                if [entry.index for entry in entries] != list(range(len(texts))):
                    raise ValueError("Embedding response indexes do not match the request")
                vectors = [entry.embedding for entry in entries]
            else:
                # First model initialization may fetch and cache the optional ONNX model.
                with self._load_lock:
                    model = self._local
                generator = model.query_embed(texts) if query else model.passage_embed(texts)
                vectors = [vector.tolist() for vector in islice(generator, len(texts) + 1)]
            if len(vectors) != len(texts) or any(len(v) != self.dimension or not all(math.isfinite(x) for x in v)
                                                 or not any(v) for v in vectors):
                raise ValueError("Embedding response dimensions or values are invalid")
            return vectors
        except openai.APITimeoutError as error:
            raise AppError(504, "PROVIDER_TIMEOUT", "Embedding provider timed out") from error
        except (ImportError, OSError, openai.APIConnectionError, openai.RateLimitError, openai.AuthenticationError,
                openai.InternalServerError) as error:
            raise AppError(503, "PROVIDER_UNAVAILABLE", "Embedding provider is unavailable") from error
        except (openai.OpenAIError, ValueError, RuntimeError) as error:
            raise AppError(502, "INVALID_EMBEDDING", "Embedding provider failed to return compatible vectors") from error

    def _hashed(self, text: str) -> list[float]:
        counts = Counter(re.findall(r"\w+", text.casefold())) or Counter({"(no tokens)": 1})
        vector = [0.0] * self.dimension
        for token, count in counts.items():
            digest = hashlib.blake2b(token.encode(), digest_size=8).digest()
            index = int.from_bytes(digest, "little") % self.dimension
            vector[index] += 1 + math.log(count)
        norm = math.sqrt(sum(value * value for value in vector))
        return [value / norm for value in vector]
