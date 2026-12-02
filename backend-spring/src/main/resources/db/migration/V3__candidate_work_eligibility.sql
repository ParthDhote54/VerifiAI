ALTER TABLE candidate
    ADD COLUMN region varchar(2) CHECK (region ~ '^[A-Z]{2}$'),
    ADD COLUMN work_authorizations jsonb CHECK (jsonb_typeof(work_authorizations) = 'array');

ALTER TABLE preference_event ADD COLUMN provider_model varchar(160);
