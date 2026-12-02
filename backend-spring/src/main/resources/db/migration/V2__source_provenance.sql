ALTER TABLE job_source ADD COLUMN details jsonb;

UPDATE job_source AS alias
SET details = CASE
    WHEN canonical.details #>> '{source,name}' = alias.source
     AND canonical.details #>> '{source,externalId}' = alias.source_id THEN canonical.details
    ELSE jsonb_set(canonical.details, '{source}', jsonb_build_object(
        'name', alias.source,
        'externalId', alias.source_id,
        'url', NULL,
        'synthetic', canonical.details #> '{source,synthetic}'
    ))
END
FROM job_opportunity AS canonical WHERE canonical.id = alias.job_id;

ALTER TABLE job_source ALTER COLUMN details SET NOT NULL;
