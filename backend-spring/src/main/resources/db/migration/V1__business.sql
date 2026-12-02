CREATE TABLE candidate (
    id uuid PRIMARY KEY,
    owner varchar(80) NOT NULL UNIQUE,
    name varchar(100) NOT NULL,
    experience_years numeric(4,2),
    skills jsonb NOT NULL,
    rules jsonb NOT NULL,
    preference_version bigint NOT NULL CHECK (preference_version >= 0),
    row_version bigint NOT NULL,
    created_at timestamptz NOT NULL,
    updated_at timestamptz NOT NULL,
    CHECK (experience_years BETWEEN 0 AND 60)
);
CREATE TABLE preference_event (
    id uuid PRIMARY KEY,
    candidate_id uuid NOT NULL REFERENCES candidate(id),
    version bigint NOT NULL,
    operations jsonb NOT NULL,
    created_at timestamptz NOT NULL,
    UNIQUE (candidate_id, version)
);
CREATE TABLE job_opportunity (
    id uuid PRIMARY KEY,
    fingerprint varchar(64) NOT NULL UNIQUE,
    identity_key varchar(64) NOT NULL,
    role varchar(40),
    employment_type varchar(24),
    details jsonb NOT NULL,
    created_at timestamptz NOT NULL,
    updated_at timestamptz NOT NULL
);
CREATE INDEX job_identity_idx ON job_opportunity(identity_key);
CREATE INDEX job_role_type_idx ON job_opportunity(role, employment_type);
CREATE TABLE job_source (
    source varchar(60) NOT NULL,
    source_id varchar(160) NOT NULL,
    job_id uuid NOT NULL REFERENCES job_opportunity(id),
    payload_hash varchar(64) NOT NULL,
    created_at timestamptz NOT NULL,
    updated_at timestamptz NOT NULL,
    PRIMARY KEY (source, source_id)
);
CREATE INDEX job_source_job_idx ON job_source(job_id);
CREATE TABLE recommendation_run (
    id uuid PRIMARY KEY,
    candidate_id uuid NOT NULL REFERENCES candidate(id),
    preference_version bigint NOT NULL,
    status varchar(12) NOT NULL CHECK (status IN ('RUNNING','SUCCEEDED','FAILED')),
    mode varchar(12) NOT NULL,
    snapshot jsonb NOT NULL,
    result jsonb,
    error_code varchar(40),
    row_version bigint NOT NULL,
    created_at timestamptz NOT NULL,
    finished_at timestamptz
);
CREATE INDEX run_candidate_idx ON recommendation_run(candidate_id, created_at DESC);
CREATE INDEX run_status_idx ON recommendation_run(status, created_at);
CREATE TABLE audit_event (
    id uuid PRIMARY KEY,
    candidate_id uuid REFERENCES candidate(id),
    actor varchar(80) NOT NULL,
    action varchar(40) NOT NULL,
    object_id uuid,
    created_at timestamptz NOT NULL
);
