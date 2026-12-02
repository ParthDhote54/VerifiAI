from alembic import op


revision = "0001_retrieval"
down_revision = None
branch_labels = None
depends_on = None


def upgrade():
    op.execute("""
        CREATE TABLE intelligence.job_embedding (
            job_id uuid NOT NULL,
            content_hash varchar(64) NOT NULL CHECK (content_hash ~ '^[a-f0-9]{64}$'),
            model varchar(160) NOT NULL,
            dimension smallint NOT NULL CHECK (dimension BETWEEN 32 AND 1536),
            search_terms tsvector NOT NULL,
            embedding vector NOT NULL CHECK (vector_dims(embedding) = dimension),
            generated_at timestamptz NOT NULL DEFAULT now(),
            PRIMARY KEY (job_id, content_hash, model)
        )
    """)
    op.execute("""
        CREATE TABLE intelligence.ai_trace (
            id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
            correlation_id varchar(64) NOT NULL,
            operation varchar(20) NOT NULL,
            provider varchar(160) NOT NULL,
            outcome varchar(40) NOT NULL,
            elapsed_ms integer NOT NULL CHECK (elapsed_ms >= 0),
            created_at timestamptz NOT NULL DEFAULT now()
        )
    """)
    op.execute("CREATE INDEX ai_trace_correlation_idx ON intelligence.ai_trace (correlation_id)")


def downgrade():
    op.execute("DROP TABLE intelligence.ai_trace")
    op.execute("DROP TABLE intelligence.job_embedding")
