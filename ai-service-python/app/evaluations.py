"""Typed, synthetic-only reports and comparisons stored by the intelligence service."""

from datetime import datetime
from enum import StrEnum
from typing import Annotated, Literal
from uuid import UUID, uuid4

from fastapi import APIRouter, Query
from pydantic import Field, model_validator
from sqlalchemy import text

from app.errors import AppError
from app.schemas import Contract


class Configuration(StrEnum):
    KEYWORD = "KEYWORD"
    SEMANTIC = "SEMANTIC"
    HYBRID = "HYBRID"
    HYBRID_IMPROVED = "HYBRID_IMPROVED"
    VALIDATED = "VALIDATED"


class Category(StrEnum):
    RANKING = "RANKING"
    EXTRACTION = "EXTRACTION"
    EVOLUTION = "EVOLUTION"
    DECISION = "DECISION"
    EVIDENCE = "EVIDENCE"
    FAIRNESS = "FAIRNESS"
    DUPLICATE = "DUPLICATE"


Rate = Annotated[float, Field(ge=0, le=1)]
Millis = Annotated[float, Field(ge=0, le=21_600_000)]
Identifier = Annotated[str, Field(min_length=1, max_length=100, pattern=r"^[a-zA-Z0-9_.:-]+$")]
PublicValue = Annotated[str, Field(max_length=400, pattern=r"^[A-Za-z0-9,:_ |./+-]*$")]
Split = Literal["development", "calibration", "held-out", "critical", "all"]
DATASET_TYPE = "synthetic"
METRIC_VERSION = "ranking-v1"


class Metrics(Contract):
    configuration: Configuration
    precisionAtK: Rate | None = None
    precisionReturned: Rate | None = None
    recallAtK: Rate | None = None
    ndcgAtK: Rate | None = None
    mrr: Rate | None = None
    coverage: Rate | None = None
    relevantCoverage: Rate | None = None
    emptyResultRate: Rate | None = None
    hardViolationRate: Rate | None = None
    unsupportedClaimRate: Rate | None = None
    medianLatencyMs: Millis | None = None
    p95LatencyMs: Millis | None = None
    medianRetrievalMs: Millis | None = None
    p95RetrievalMs: Millis | None = None
    errorRate: Rate


class AuxiliaryMetrics(Contract):
    extractionAccuracy: Rate | None = None
    fieldPrecision: Rate | None = None
    fieldRecall: Rate | None = None
    operationAccuracy: Rate | None = None
    negativePreferenceAccuracy: Rate | None = None
    conditionalExceptionAccuracy: Rate | None = None
    retentionAccuracy: Rate | None = None
    ambiguityAccuracy: Rate | None = None
    incorrectAcceptanceRate: Rate | None = None
    incorrectRejectionRate: Rate | None = None
    missingInformationAccuracy: Rate | None = None
    conditionalDecisionAccuracy: Rate | None = None
    supportedClaimRate: Rate | None = None
    evidenceReferenceAccuracy: Rate | None = None
    historicalConsistency: Rate | None = None
    duplicatePrecision: Rate | None = None
    duplicateRecall: Rate | None = None
    fairnessConsistency: Rate | None = None
    tokenUsage: int | None = Field(default=None, ge=0)
    estimatedCostUsd: float | None = Field(default=None, ge=0)


class Finding(Contract):
    id: Identifier
    category: Category
    message: PublicValue
    configuration: Configuration | None = None


class CaseResult(Contract):
    id: Identifier
    category: Category
    configuration: Configuration | None = None
    outcome: Literal["PASS", "FAIL", "ERROR", "MEASURED"]
    expected: PublicValue
    actual: PublicValue


class EvaluationInput(Contract):
    datasetVersion: Identifier
    datasetDigest: str = Field(pattern=r"^[a-f0-9]{64}$")
    datasetType: Literal["synthetic"]
    metricVersion: Literal["ranking-v1"]
    split: Split
    codeVersion: str = Field(pattern=r"^[a-f0-9]{7,40}(?:-working-tree)?$")
    startedAt: datetime
    completedAt: datetime
    status: Literal["SUCCEEDED", "REGRESSION", "PARTIAL", "FAILED"]
    scenarioCount: int = Field(ge=1, le=1000)
    k: int = Field(ge=1, le=20)
    repeats: int = Field(ge=1, le=10)
    warmup: bool
    embeddingModel: Annotated[str, Field(max_length=160, pattern=r"^[a-zA-Z0-9_.:/-]+$")]
    rankingProfiles: dict[Configuration, Identifier] = Field(max_length=5)
    rankingParameters: dict[Configuration, dict[Identifier, float]] = Field(max_length=5)
    metrics: list[Metrics] = Field(max_length=5)
    auxiliary: AuxiliaryMetrics
    cases: list[CaseResult] = Field(min_length=1, max_length=1200)

    @model_validator(mode="after")
    def verify(self):
        if not self.startedAt.utcoffset() == self.completedAt.utcoffset() or self.startedAt.tzinfo is None or self.completedAt < self.startedAt:
            raise ValueError("Evaluation times must be ordered with timezone offsets")
        if self.scenarioCount != len({case.id for case in self.cases}):
            raise ValueError("Scenario count differs from unique executed cases")
        keys = {(case.id, case.configuration) for case in self.cases}
        if len(keys) != len(self.cases):
            raise ValueError("Duplicate evaluation outcomes")
        if len({metric.configuration for metric in self.metrics}) != len(self.metrics):
            raise ValueError("Duplicate ranking configurations")
        if any(len(parameters) > 12 for parameters in self.rankingParameters.values()):
            raise ValueError("Too many ranking parameters")
        return self


class EvaluationSummary(Contract):
    id: UUID
    datasetVersion: Identifier
    datasetDigest: str
    datasetType: Literal["synthetic"]
    metricVersion: Literal["ranking-v1"]
    split: Split
    codeVersion: str
    startedAt: datetime
    completedAt: datetime
    status: Literal["SUCCEEDED", "REGRESSION", "PARTIAL", "FAILED"]
    scenarioCount: int
    k: int
    repeats: int
    warmup: bool
    embeddingModel: str
    rankingProfiles: dict[Configuration, Identifier]
    rankingParameters: dict[Configuration, dict[Identifier, float]]
    metrics: list[Metrics]
    auxiliary: AuxiliaryMetrics
    failures: list[Finding]
    regressions: list[Finding]


class EvaluationReport(EvaluationSummary):
    cases: list[CaseResult]


class EvaluationPage(Contract):
    items: list[EvaluationSummary]


def comparisons(current, previous):
    """Compare like-for-like report dimensions and identify regressions."""
    if previous is None:
        return []
    old = {row.configuration: row for row in previous.metrics}
    findings = []
    incomplete = {"PARTIAL", "FAILED"}
    comparable = current.status not in incomplete and previous.status not in incomplete
    for row in current.metrics if comparable else ():
        before = old.get(row.configuration)
        if before is None:
            continue
        for key, higher_is_better in (("precisionAtK", True), ("recallAtK", True), ("ndcgAtK", True),
                                      ("hardViolationRate", False), ("unsupportedClaimRate", False), ("errorRate", False)):
            actual, prior = getattr(row, key), getattr(before, key)
            if actual is None or prior is None:
                continue
            deteriorated = prior - actual if higher_is_better else actual - prior
            if deteriorated > (1e-8 if key in {"hardViolationRate", "unsupportedClaimRate"} else 0.02 + 1e-8):
                findings.append(Finding(id=key, category=Category.RANKING, configuration=row.configuration,
                                        message=f"{key} changed from {prior:.4f} to {actual:.4f}"))
    prior_passed = {(case.id, case.configuration) for case in previous.cases if case.outcome == "PASS"}
    findings.extend(Finding(id=case.id, category=case.category, configuration=case.configuration,
                            message="Previously passing case now failed") for case in current.cases
                    if (case.id, case.configuration) in prior_passed and case.outcome in {"FAIL", "ERROR"})
    return findings[:100]


def findings(report):
    return [Finding(id=case.id, category=case.category, configuration=case.configuration,
                    message=f"Expected {case.expected} and observed {case.actual}"[:400])
            for case in report.cases if case.outcome in {"FAIL", "ERROR"}][:100]


class EvaluationStore:
    def __init__(self, engine):
        self.engine = engine

    def save(self, report: EvaluationInput) -> EvaluationReport:
        identity = dict(digest=report.datasetDigest, split=report.split, model=report.embeddingModel, k=report.k,
                        metric=report.metricVersion)
        with self.engine.begin() as conn:
            # Serialize comparisons so concurrent publications cannot skip a predecessor.
            conn.execute(text("SELECT pg_advisory_xact_lock(741823641)"))
            previous = conn.execute(text("""
                SELECT report FROM intelligence.evaluation_run
                WHERE dataset_digest=:digest AND split=:split AND embedding_model=:model AND k=:k AND metric_version=:metric
                  AND report->>'status' IN ('SUCCEEDED', 'REGRESSION')
                ORDER BY sequence DESC LIMIT 1
            """), identity).scalar_one_or_none()
            regressions = comparisons(report, EvaluationReport.model_validate(previous) if previous else None)
            saved = EvaluationReport.model_validate(report.model_dump() | dict(
                id=uuid4(), failures=findings(report), regressions=regressions,
                status="REGRESSION" if regressions and report.status == "SUCCEEDED" else report.status))
            conn.execute(text("""
                INSERT INTO intelligence.evaluation_run (id, dataset_digest, split, embedding_model, k, metric_version, report)
                VALUES (:id, :digest, :split, :model, :k, :metric, CAST(:report AS jsonb))
            """), identity | dict(id=saved.id, report=saved.model_dump_json()))
        return saved

    def list(self, limit: int) -> EvaluationPage:
        with self.engine.connect() as conn:
            rows = conn.execute(text("""
                SELECT report - 'cases' FROM intelligence.evaluation_run ORDER BY sequence DESC LIMIT :limit
            """), {"limit": limit}).scalars().all()
        return EvaluationPage(items=[EvaluationSummary.model_validate(row) for row in rows])

    def get(self, run_id: UUID) -> EvaluationReport:
        with self.engine.connect() as conn:
            row = conn.execute(text("SELECT report FROM intelligence.evaluation_run WHERE id=:id"), {"id": run_id}).scalar_one_or_none()
        if row is None:
            raise AppError(404, "EVALUATION_NOT_FOUND", "Evaluation run was not found")
        return EvaluationReport.model_validate(row)


def evaluation_routes(store: EvaluationStore):
    router = APIRouter(prefix="/internal/v1/evaluations/runs", tags=["evaluation"])

    @router.get("", response_model=EvaluationPage)
    def history(limit: Annotated[int, Query(ge=1, le=20)] = 10):
        return store.list(limit)

    @router.get("/{run_id}", response_model=EvaluationReport)
    def details(run_id: UUID):
        return store.get(run_id)

    @router.post("", response_model=EvaluationReport, status_code=201)
    def save(report: EvaluationInput):
        return store.save(report)

    return router
