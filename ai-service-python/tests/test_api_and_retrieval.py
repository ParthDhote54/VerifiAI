import os
from uuid import uuid4

import pytest
from fastapi.testclient import TestClient

from app.config import Settings
from app.embeddings import Embeddings
from app.main import create_app
from app.retrieval import Retrieval


TOKEN = "test-only-internal-ai-token"
HEADERS = {"Authorization": f"Bearer {TOKEN}", "X-Correlation-ID": "verifiai-integration"}
PREFIX = "/internal/v1"


def settings(url="postgresql+psycopg://fake:fake@127.0.0.1:1/verifiai", **overrides):
    return Settings(database_url=url, service_token=TOKEN, **overrides)


def test_http_contract_authentication_correlation_and_bounded_payload(monkeypatch):
    monkeypatch.setattr(Retrieval, "trace", lambda *_: None)
    with TestClient(create_app(settings())) as client:
        path = PREFIX + "/preferences/extract"
        payload = {"message": "Prefer Bengaluru", "version": 0, "rules": [], "context": []}
        response = client.post(path, json=payload)
        assert response.status_code == 401
        assert response.json()["code"] == "UNAUTHENTICATED"
        response = client.post(path, json=payload, headers=HEADERS)
        assert response.status_code == 200
        assert response.headers["X-Correlation-ID"] == HEADERS["X-Correlation-ID"]
        assert response.json()["providerModel"] == "demo-rules-v2"
        assert response.json()["operations"][0]["rule"]["values"] == ["bengaluru"]
        invalid = client.post(path, json=payload | {"owner": "private"}, headers=HEADERS)
        assert invalid.status_code == 422 and "private" not in invalid.text
        assert client.post(path, content=b"x" * (2 * 1024 * 1024 + 1), headers=HEADERS).status_code == 413


def test_database_unavailable_is_explicit_and_sanitized():
    with TestClient(create_app(settings())) as client:
        assert client.get("/health").status_code == 200
        response = client.get("/ready")
        assert response.status_code == 503
        assert response.json()["code"] == "DATABASE_UNAVAILABLE"
        assert "127.0.0.1" not in response.text


def test_demo_vectors_deterministic_and_dimension_checked():
    engine = Embeddings(settings())
    vectors = engine.generate(["Java backend internship", "Java backend internship", "UI design" ])
    assert len(vectors[0]) == engine.dimension
    assert vectors[0] == vectors[1] != vectors[2]


@pytest.mark.postgres
def test_pgvector_index_queries_stale_versions_and_model_isolation():
    url = os.getenv("VERIFIAI_TEST_DATABASE_URL")
    if not url:
        pytest.skip("Set VERIFIAI_TEST_DATABASE_URL for migrated pgvector integration")
    backend, frontend = str(uuid4()), str(uuid4())
    refs = [{"id": backend, "contentHash": "a" * 64}, {"id": frontend, "contentHash": "b" * 64}]
    jobs = [ref | {"text": body} for ref, body in zip(refs, ["Java backend Spring Boot", "Accessible UI and React"], strict=True)]
    base = {"query": "Java backend Spring Boot", "limit": 2, "jobs": [
        {"ref": ref, "skillOverlap": 0, "preferenceMatch": 0, "freshness": 0} for ref in refs]}
    with TestClient(create_app(settings(url))) as client:
        assert client.get("/ready").status_code == 200
        first = client.post(PREFIX + "/jobs/index", json={"jobs": jobs}, headers=HEADERS)
        assert first.status_code == 200, first.text
        assert first.json() == {"indexed": 2, "cached": 0}
        assert client.post(PREFIX + "/jobs/index", json={"jobs": jobs}, headers=HEADERS).json() == {"indexed": 0, "cached": 2}
        for mode in ("KEYWORD", "SEMANTIC", "HYBRID"):
            request = base | {"mode": mode}
            response = client.post(PREFIX + "/jobs/search", json=request, headers=HEADERS)
            assert response.status_code == 200, response.text
            assert response.json()["ranked"][0]["ref"]["id"] == backend
            assert client.post(PREFIX + "/jobs/search", json=request, headers=HEADERS).json()["ranked"] == response.json()["ranked"]
        stale = {"ref": refs[0] | {"contentHash": "c" * 64}, "skillOverlap": 0, "preferenceMatch": 0, "freshness": 0}
        response = client.post(PREFIX + "/jobs/search", json=base | {"mode": "HYBRID", "jobs": [stale]}, headers=HEADERS)
        assert response.status_code == 409 and response.json()["code"] == "INDEX_OUT_OF_DATE"
    with TestClient(create_app(settings(url, embedding_dimension=128))) as different_model:
        response = different_model.post(PREFIX + "/jobs/search", json=base | {"mode": "SEMANTIC"}, headers=HEADERS)
        assert response.status_code == 409 and response.json()["code"] == "INDEX_OUT_OF_DATE"
