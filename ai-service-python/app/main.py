import json
import logging
import re
from contextlib import asynccontextmanager
from secrets import compare_digest
from time import perf_counter
from uuid import uuid4

from fastapi import FastAPI, Request
from fastapi.concurrency import run_in_threadpool
from fastapi.exceptions import RequestValidationError
from sqlalchemy.exc import SQLAlchemyError
from starlette.datastructures import Headers, MutableHeaders
from starlette.responses import JSONResponse

from app.config import Settings
from app.embeddings import Embeddings
from app.errors import AppError
from app.evaluations import EvaluationStore, evaluation_routes
from app.preferences import DemoExtractor, OpenAIExtractor
from app.retrieval import Retrieval
from app.schemas import ExtractionRequest, ExtractionResponse, IndexRequest, IndexResult, SearchRequest, SearchResult

log = logging.getLogger("uvicorn.error")
MAX_BODY = 2 * 1024 * 1024


def error_response(status, code, message, correlation):
    return JSONResponse(status_code=status, content={"code": code, "message": message, "correlationId": correlation})


class RequestBoundary:
    def __init__(self, app, service_token):
        self.app = app
        self.authorization = f"Bearer {service_token}".encode()

    async def __call__(self, scope, receive, send):
        if scope["type"] != "http":
            await self.app(scope, receive, send)
            return
        headers = Headers(scope=scope)
        supplied = headers.get("X-Correlation-ID", "")
        correlation = supplied if re.fullmatch(r"[A-Za-z0-9._-]{1,64}", supplied) else str(uuid4())
        scope.setdefault("state", {})["correlation_id"] = correlation

        async def send_with_correlation(message):
            if message["type"] == "http.response.start":
                MutableHeaders(scope=message)["X-Correlation-ID"] = correlation
            await send(message)

        if scope["path"].startswith("/internal/"):
            if not compare_digest(headers.get("authorization", "").encode(), self.authorization):
                response = error_response(401, "UNAUTHENTICATED", "Service authentication required", correlation)
                await response(scope, receive, send_with_correlation)
                return
            if scope["method"] == "POST":
                body = bytearray()
                while True:
                    event = await receive()
                    if event["type"] == "http.disconnect":
                        return
                    chunk = event.get("body", b"")
                    if len(body) + len(chunk) > MAX_BODY:
                        response = error_response(413, "PAYLOAD_TOO_LARGE", "Request exceeds 2 MiB", correlation)
                        await response(scope, receive, send_with_correlation)
                        return
                    body.extend(chunk)
                    if not event.get("more_body", False):
                        break
                original_receive = receive

                async def replay():
                    nonlocal body
                    if body is None:
                        return await original_receive()
                    raw, body = bytes(body), None
                    return {"type": "http.request", "body": raw, "more_body": False}

                receive = replay
        await self.app(scope, receive, send_with_correlation)


def create_app(settings: Settings | None = None) -> FastAPI:
    settings = settings or Settings.from_env()
    embeddings = Embeddings(settings)
    retrieval = Retrieval(settings, embeddings)
    extractor = DemoExtractor() if settings.preference_provider == "demo" else OpenAIExtractor(settings)

    @asynccontextmanager
    async def lifespan(_app):
        if embeddings.mode == "local":
            # Start serving only once the local model can encode a document.
            started = perf_counter()
            await run_in_threadpool(embeddings.generate, ["Backend engineering"])
            log.info("Local embedding model ready model=%s elapsedMs=%d", embeddings.name,
                     int((perf_counter() - started) * 1000))
        yield

    app = FastAPI(title="VerifiAI Intelligence API", version="1.0", lifespan=lifespan)
    app.add_middleware(RequestBoundary, service_token=settings.service_token.get_secret_value())
    app.include_router(evaluation_routes(EvaluationStore(retrieval.engine)))

    @app.exception_handler(RequestValidationError)
    async def invalid(request: Request, _error):
        return error_response(422, "INVALID_REQUEST", "Request contains missing or invalid fields", request.state.correlation_id)

    @app.exception_handler(AppError)
    async def known_failure(request: Request, error: AppError):
        return error_response(error.status, error.code, error.message, request.state.correlation_id)

    @app.exception_handler(SQLAlchemyError)
    async def database_failure(request: Request, _error):
        return error_response(503, "DATABASE_UNAVAILABLE", "AI database operation failed", request.state.correlation_id)

    def execute(request: Request, operation, provider, action):
        started = perf_counter()
        outcome = "OK"
        try:
            return action()
        except AppError as error:
            outcome = error.code
            raise
        except SQLAlchemyError:
            outcome = "DATABASE_UNAVAILABLE"
            raise
        except (ValueError, TypeError, AttributeError):
            outcome = "INVALID_RESULT"
            raise AppError(502, "INVALID_RESULT", "AI operation produced an invalid result") from None
        finally:
            correlation = request.state.correlation_id
            elapsed = int((perf_counter() - started) * 1000)
            log.info(json.dumps({"correlationId": correlation, "operation": operation, "provider": provider,
                                 "outcome": outcome, "elapsedMs": elapsed}))
            try:
                retrieval.trace(correlation, operation, provider, outcome, elapsed)
            except SQLAlchemyError:
                log.warning(json.dumps({"correlationId": correlation, "outcome": "TRACE_UNAVAILABLE"}))

    @app.get("/health")
    def health():
        return {"status": "up"}

    @app.get("/ready")
    def ready():
        retrieval.ready()
        return {"status": "ready", "preferences": extractor.name, "embeddings": embeddings.name}

    @app.post("/internal/v1/preferences/extract", response_model=ExtractionResponse)
    def extract(request: Request, body: ExtractionRequest):
        result = execute(request, "EXTRACT", extractor.name, lambda: extractor.extract(body).require_evidence(body.message))
        return ExtractionResponse(**result.model_dump(), providerModel=extractor.name)

    @app.post("/internal/v1/evaluations/preferences/extract", response_model=ExtractionResponse)
    def extract_for_evaluation(request: Request, body: ExtractionRequest):
        demo = DemoExtractor()
        result = execute(request, "EVALUATE_EXTRACT", demo.name, lambda: demo.extract(body).require_evidence(body.message))
        return ExtractionResponse(**result.model_dump(), providerModel=demo.name)

    @app.post("/internal/v1/jobs/index", response_model=IndexResult)
    def index(request: Request, body: IndexRequest):
        return execute(request, "INDEX", embeddings.name, lambda: retrieval.index(body))

    @app.post("/internal/v1/jobs/search", response_model=SearchResult)
    def search(request: Request, body: SearchRequest):
        return execute(request, "SEARCH", embeddings.name, lambda: retrieval.search(body))

    return app
