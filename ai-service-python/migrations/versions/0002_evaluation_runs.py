from alembic import op


revision = "0002_evaluation_runs"
down_revision = "0001_retrieval"
branch_labels = None
depends_on = None


def upgrade():
    op.execute("""
        CREATE TABLE intelligence.evaluation_run (
            id uuid PRIMARY KEY,
            sequence bigint GENERATED ALWAYS AS IDENTITY UNIQUE,
            dataset_digest varchar(64) NOT NULL,
            split varchar(20) NOT NULL,
            embedding_model varchar(160) NOT NULL,
            k smallint NOT NULL CHECK (k BETWEEN 1 AND 20),
            metric_version varchar(32) NOT NULL,
            report jsonb NOT NULL,
            recorded_at timestamptz NOT NULL DEFAULT now()
        )
    """)
    op.execute("""
        CREATE INDEX evaluation_reference_idx ON intelligence.evaluation_run
        (dataset_digest, split, embedding_model, k, metric_version, sequence DESC)
    """)


def downgrade():
    op.execute("DROP TABLE intelligence.evaluation_run")
