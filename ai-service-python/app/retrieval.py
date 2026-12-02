from time import perf_counter

from sqlalchemy import create_engine, text

from app.config import Settings
from app.embeddings import Embeddings
from app.errors import AppError
from app.schemas import Components, IndexRequest, IndexResult, Mode, Ranked, SearchRequest, SearchResult


_ELIGIBLE = """
    WITH requested AS (
        SELECT * FROM unnest(CAST(:ids AS uuid[]), CAST(:hashes AS text[])) AS ref(job_id, content_hash)
    ), eligible AS (
        SELECT job.* FROM intelligence.job_embedding job JOIN requested USING (job_id, content_hash)
        WHERE job.model = :model AND job.dimension = :dimension
    )
"""
_KEYWORD = _ELIGIBLE + """
    , terms AS (
        SELECT to_tsquery('english', string_agg(quote_literal(lexeme), ' | ')) AS query
        FROM unnest(tsvector_to_array(to_tsvector('english', :query))) AS lexeme
    )
    SELECT job_id, ts_rank_cd(search_terms, terms.query, 32) AS score
    FROM eligible CROSS JOIN terms WHERE search_terms @@ terms.query
    ORDER BY score DESC, content_hash, job_id
"""
_SEMANTIC = _ELIGIBLE + """
    SELECT job_id, 1 - (embedding <=> CAST(:vector AS vector)) AS score
    FROM eligible WHERE 1 - (embedding <=> CAST(:vector AS vector)) >= :threshold
    ORDER BY score DESC, content_hash, job_id
"""
_HYBRID_MODES = (Mode.HYBRID, Mode.HYBRID_IMPROVED)
_COMPONENTS = ("retrieval", "skillOverlap", "preferenceMatch", "freshness")
_ROLE_WEIGHT = 0.20
_RRF_K = 60


class Retrieval:
    def __init__(self, settings: Settings, embeddings: Embeddings):
        self.settings = settings
        self.embeddings = embeddings
        self.engine = create_engine(settings.database_url.get_secret_value(), pool_pre_ping=True, pool_size=5, max_overflow=5,
                                    pool_timeout=4, hide_parameters=True,
                                    connect_args={"connect_timeout": 4, "options": "-c statement_timeout=6000"})

    def ready(self):
        with self.engine.connect() as conn:
            conn.execute(text("SELECT 'intelligence.job_embedding'::regclass, vector_dims('[1,0]'::vector)"))

    def trace(self, correlation, operation, provider, outcome, elapsed_ms):
        with self.engine.begin() as conn:
            conn.execute(text("""INSERT INTO intelligence.ai_trace (correlation_id, operation, provider, outcome, elapsed_ms)
                VALUES (:correlation, :operation, :provider, :outcome, :elapsed)"""),
                         dict(correlation=correlation, operation=operation, provider=provider, outcome=outcome, elapsed=elapsed_ms))

    def index(self, request: IndexRequest) -> IndexResult:
        params = self._parameters(request.jobs)
        with self.engine.connect() as conn:
            existing = set(conn.execute(text(_ELIGIBLE + "SELECT job_id, content_hash FROM eligible"), params).tuples())
        missing = [doc for doc in request.jobs if (doc.id, doc.contentHash) not in existing]
        if not missing:
            return IndexResult(indexed=0, cached=len(request.jobs))
        vectors = self.embeddings.generate([doc.text for doc in missing])
        rows = [dict(id=doc.id, content_hash=doc.contentHash, model=params["model"], dimension=params["dimension"],
                     search_text=doc.text, vector=self._vector(vector)) for doc, vector in zip(missing, vectors, strict=True)]
        with self.engine.begin() as conn:
            conn.execute(text("""
                INSERT INTO intelligence.job_embedding (job_id, content_hash, model, dimension, search_terms, embedding)
                VALUES (:id, :content_hash, :model, :dimension, to_tsvector('english', :search_text), CAST(:vector AS vector))
                ON CONFLICT (job_id, content_hash, model) DO NOTHING
            """), rows)
        return IndexResult(indexed=len(missing), cached=len(existing))

    def search(self, request: SearchRequest) -> SearchResult:
        start = perf_counter()
        query = request.query.strip()
        params = self._parameters([job.ref for job in request.jobs])
        semantic = request.mode in (Mode.SEMANTIC, *_HYBRID_MODES) and bool(query)
        if semantic and request.jobs:
            params["vector"] = self._vector(self.embeddings.generate([query], query=True)[0])
            default_threshold = 0.04 if self.embeddings.mode == "demo" else 0.40
            params["threshold"] = self.settings.semantic_min_similarity if self.settings.semantic_min_similarity is not None else default_threshold
        keyword_hits, semantic_hits = {}, {}
        if request.jobs:
            with self.engine.connect() as conn:
                count = conn.execute(text(_ELIGIBLE + "SELECT count(*) FROM eligible"), params).scalar_one()
                if count != len(request.jobs):
                    raise AppError(409, "INDEX_OUT_OF_DATE", "A requested job version needs indexing")
                if query and request.mode in (Mode.KEYWORD, *_HYBRID_MODES):
                    keyword_hits = dict(conn.execute(text(_KEYWORD), params | {"query": query}).tuples().all())
                if semantic:
                    semantic_hits = dict(conn.execute(text(_SEMANTIC), params).tuples().all())
        ranked = self._rank(request, query, keyword_hits, semantic_hits)
        profile, parameters = self._ranking_profile(request.mode, params.get("threshold"))
        return SearchResult(mode=request.mode, embeddingModel=self.embeddings.name, retrievalMs=int((perf_counter() - start) * 1000),
                            ranked=ranked, rankingProfile=profile, rankingParameters=parameters)

    def _ranking_profile(self, mode, threshold):
        options = {"semanticMinSimilarity": threshold} if threshold is not None else {}
        if mode == Mode.KEYWORD:
            return "postgres-fts-v1", options
        if mode == Mode.SEMANTIC:
            return "cosine-v1", options
        options.update(dict(zip(_COMPONENTS, self.settings.weights, strict=True)), rrfK=_RRF_K)
        if mode == Mode.HYBRID:
            return "hybrid-rrf-v1", options
        return "hybrid-role-v2", options | {"roleFit": _ROLE_WEIGHT}

    def _rank(self, request, query, keyword, semantic):
        if not query:
            relevance = {job.ref.id: 0.0 for job in request.jobs}
        elif request.mode == Mode.KEYWORD:
            relevance = keyword
        elif request.mode == Mode.SEMANTIC:
            relevance = semantic
        else:
            relevance = {}
            for hits in (keyword, semantic):
                for rank, job_id in enumerate(hits, 1):
                    relevance[job_id] = relevance.get(job_id, 0.0) + (_RRF_K + 1) / (2 * (_RRF_K + rank))
        ranked = []
        for job in request.jobs:
            if job.ref.id not in relevance:
                continue
            retrieval = max(0.0, min(1.0, relevance[job.ref.id]))
            parts = Components(retrieval=retrieval, skillOverlap=job.skillOverlap, preferenceMatch=job.preferenceMatch,
                               freshness=job.freshness, roleFit=job.roleFit)
            score = retrieval
            if request.mode in _HYBRID_MODES:
                components = (retrieval, job.skillOverlap, job.preferenceMatch, job.freshness)
                score = min(1.0, sum(part * weight for part, weight in zip(components, self.settings.weights, strict=True)))
                if request.mode == Mode.HYBRID_IMPROVED and job.roleFit is not None:
                    score = (1 - _ROLE_WEIGHT) * score + _ROLE_WEIGHT * job.roleFit
            ranked.append(Ranked(ref=job.ref, score=score, components=parts))
        ranked.sort(key=lambda item: (-item.score, item.ref.contentHash, str(item.ref.id)))
        return ranked[:request.limit]

    def _parameters(self, refs):
        return dict(ids=[ref.id for ref in refs], hashes=[ref.contentHash for ref in refs],
                    model=self.embeddings.name, dimension=self.embeddings.dimension)

    @staticmethod
    def _vector(vector):
        return "[" + ",".join(map(str, vector)) + "]"
