# Acceptance criteria

- Create, read and update an owned candidate. A different candidate receives no record. Only the catalogue administrator can import.
- Preference update is atomic and requires the expected version. Confirm an explicit change preserves unrelated fields and stale writes return 409. Unclear and contradictory input leaves state unchanged.
- Import at least 200 synthetic records, including expiry, unknown fields, annual CTC and duplicate cases. Repeating the import creates zero new canonical jobs.
- Prove rejected senior, full-time, expired, and below-threshold cases never enter the accepted shortlist. Confirm a passing service exception and an uncertain undisclosed-pay case.
- Execute keyword, vector and hybrid pipelines. Capture Precision@K, Recall@K, violation rate, duplicate classification accuracy and latency on a labelled smoke set. Declare the embedding provider and scope of verification.
- Execute a real candidate-to-recommendation flow against both services with PostgreSQL and pgvector. Update preferences and compare the next run's version and returned jobs.
