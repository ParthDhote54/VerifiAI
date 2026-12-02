CREATE UNIQUE INDEX run_id_candidate_key ON recommendation_run (id, candidate_id);

CREATE TABLE candidate_feedback (
    id uuid PRIMARY KEY,
    candidate_id uuid NOT NULL REFERENCES candidate(id),
    run_id uuid NOT NULL,
    job_id uuid NOT NULL,
    job_content_hash varchar(64) NOT NULL,
    idempotency_key uuid NOT NULL,
    category varchar(40) NOT NULL,
    scope varchar(20) NOT NULL CHECK (scope IN ('JOB', 'PREFERENCE')),
    note varchar(500),
    requested_version bigint,
    preference_version bigint NOT NULL,
    preference_state jsonb,
    created_at timestamptz NOT NULL,
    withdrawn_at timestamptz,
    row_version integer NOT NULL,
    UNIQUE (candidate_id, idempotency_key),
    FOREIGN KEY (run_id, candidate_id) REFERENCES recommendation_run(id, candidate_id)
);

CREATE INDEX feedback_owner_history ON candidate_feedback (candidate_id, created_at DESC, id);
CREATE INDEX feedback_suppressed_jobs ON candidate_feedback (candidate_id, job_id)
    WHERE scope = 'JOB' AND category = 'NOT_INTERESTED' AND withdrawn_at IS NULL;
