from decimal import Decimal
from enum import StrEnum
from typing import Annotated, Literal
from uuid import UUID

from pydantic import BaseModel, ConfigDict, Field, field_validator, model_validator


class Contract(BaseModel):
    model_config = ConfigDict(extra="forbid", allow_inf_nan=False)


class PreferenceField(StrEnum):
    ROLE = "ROLE"
    EMPLOYMENT_TYPE = "EMPLOYMENT_TYPE"
    SKILL = "SKILL"
    EXPERIENCE_LEVEL = "EXPERIENCE_LEVEL"
    COMPENSATION = "COMPENSATION"
    LOCATION = "LOCATION"
    REMOTE_WORK = "REMOTE_WORK"
    COMPANY_TYPE = "COMPANY_TYPE"
    INDUSTRY = "INDUSTRY"
    COMPANY = "COMPANY"


class Strength(StrEnum):
    REQUIRED = "REQUIRED"
    PREFERRED = "PREFERRED"
    EXCLUDED = "EXCLUDED"
    CONDITIONAL = "CONDITIONAL"


class Kind(StrEnum):
    ADD = "ADD"
    UPDATE = "UPDATE"
    REMOVE = "REMOVE"
    REPLACE = "REPLACE"
    CLARIFY = "CLARIFY"


CATEGORIES = {
    PreferenceField.ROLE: {"BACKEND", "FORWARD_DEPLOYED", "SOFTWARE", "AI_ML", "DATA", "DEVOPS", "FRONTEND", "QA"},
    PreferenceField.EMPLOYMENT_TYPE: {"INTERNSHIP", "FULL_TIME", "CONTRACT", "PART_TIME"},
    PreferenceField.EXPERIENCE_LEVEL: {"ENTRY_LEVEL", "MID_LEVEL", "SENIOR"},
    PreferenceField.REMOTE_WORK: {"REMOTE", "HYBRID", "ONSITE"},
    PreferenceField.COMPANY_TYPE: {"PRODUCT", "FUNDED_STARTUP", "SERVICE"},
}


class Money(Contract):
    amount: Annotated[Decimal, Field(ge=0, max_digits=12, decimal_places=2)]
    currency: Literal["INR", "USD", "EUR", "GBP", "CAD", "AUD", "SGD", "AED"]
    period: Literal["MONTHLY", "ANNUAL"]
    kind: Literal["STIPEND", "BASE_SALARY", "CTC"]


Value = Annotated[str, Field(min_length=1, max_length=80)]


class Rule(Contract):
    field: PreferenceField
    strength: Strength
    values: list[Value] = Field(max_length=16)
    compensation: Money | None

    @field_validator("values")
    @classmethod
    def nonblank(cls, values):
        if any(not value.strip() for value in values):
            raise ValueError("Preference values must be nonblank")
        return values

    def validate_shape(self, removal=False):
        if self.field in CATEGORIES and not set(self.values) <= CATEGORIES[self.field]:
            raise ValueError("Unknown categorical preference value")
        if self.strength == Strength.CONDITIONAL and self.field != PreferenceField.COMPANY_TYPE:
            raise ValueError("Only company type can carry a conditional exception")
        if self.field == PreferenceField.COMPENSATION:
            if self.strength == Strength.EXCLUDED or self.values or (self.compensation is None) != removal:
                raise ValueError("Compensation needs a typed threshold")
        elif (not removal and not self.values) or ((self.strength == Strength.CONDITIONAL and not removal) != (self.compensation is not None)):
            raise ValueError("Unexpected or missing categorical preference payload")


class Operation(Contract):
    kind: Kind
    rule: Rule | None
    evidence: str = Field(min_length=1, max_length=500)

    @model_validator(mode="after")
    def shape(self):
        if not self.evidence.strip():
            raise ValueError("Supporting evidence must be nonblank")
        if self.kind == Kind.CLARIFY:
            if self.rule is not None:
                raise ValueError("A clarification cannot mutate a rule")
        elif self.rule is None:
            raise ValueError("A mutation requires a rule")
        else:
            self.rule.validate_shape(self.kind == Kind.REMOVE)
        return self


class ExtractionRequest(Contract):
    message: str = Field(min_length=1, max_length=3000)
    version: int = Field(ge=0)
    rules: list[Rule] = Field(max_length=40)
    context: list[Annotated[str, Field(max_length=500)]] = Field(max_length=8)

    @model_validator(mode="after")
    def validate_snapshot(self):
        if not self.message.strip():
            raise ValueError("Candidate message must be nonblank")
        for rule in self.rules:
            rule.validate_shape()
        return self


class Extraction(Contract):
    operations: list[Operation] = Field(max_length=24)
    clarifications: list[Annotated[str, Field(min_length=1, max_length=240)]] = Field(max_length=8)

    def require_evidence(self, message: str):
        if any(operation.evidence not in message for operation in self.operations):
            raise ValueError("Proposed evidence is absent from the message")
        return self


class ExtractionResponse(Extraction):
    providerModel: str = Field(min_length=1, max_length=160)


class JobRef(Contract):
    id: UUID
    contentHash: str = Field(pattern=r"^[a-f0-9]{64}$")


class Document(JobRef):
    text: str = Field(min_length=1, max_length=8000)


class IndexRequest(Contract):
    jobs: list[Document] = Field(min_length=1, max_length=50)

    @model_validator(mode="after")
    def unique(self):
        if len({(doc.id, doc.contentHash) for doc in self.jobs}) != len(self.jobs):
            raise ValueError("Index references must be unique")
        return self


class IndexResult(Contract):
    indexed: int = Field(ge=0)
    cached: int = Field(ge=0)


class Mode(StrEnum):
    KEYWORD = "KEYWORD"
    SEMANTIC = "SEMANTIC"
    HYBRID = "HYBRID"
    HYBRID_IMPROVED = "HYBRID_IMPROVED"


Unit = Annotated[float, Field(ge=0, le=1)]


class Signals(Contract):
    skillOverlap: Unit
    preferenceMatch: Unit
    freshness: Unit
    roleFit: Unit | None = None


class SearchJob(Signals):
    ref: JobRef


class SearchRequest(Contract):
    mode: Mode
    query: str = Field(max_length=1000)
    jobs: list[SearchJob] = Field(max_length=1000)
    limit: int = Field(ge=1, le=100)

    @model_validator(mode="after")
    def unique(self):
        if len({job.ref.id for job in self.jobs}) != len(self.jobs):
            raise ValueError("Search job IDs must be unique")
        return self


class Components(Signals):
    retrieval: Unit


class Ranked(Contract):
    ref: JobRef
    score: Unit
    components: Components


class SearchResult(Contract):
    mode: Mode
    embeddingModel: str
    retrievalMs: int = Field(ge=0)
    ranked: list[Ranked]
    rankingProfile: str
    rankingParameters: dict[str, float]
