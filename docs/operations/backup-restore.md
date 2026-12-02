# PostgreSQL backup and restore

From a quiesced Compose project, run `python scripts/backup_restore.py backup backups/verifiai.dump --project verifiai`. The script uses `pg_dump -Fc`, refuses to overwrite an existing archive and checks that tables were unchanged during the backup window. Store both the archive and manifest in restricted storage. Encrypt an archive before storing it outside a controlled host.

Run `python scripts/backup_restore.py verify backups/verifiai.dump` to restore into a newly generated Compose project and an empty database. The verifier compares counts and deterministic row digests across service-owned tables, including snapshots and evaluation reports. It removes only the newly generated recovery project and volume. The original database stays online. This verifies a logical dump in the matching PostgreSQL and extension environment. Disaster recovery time and off-site retention depend on the hosting environment.

An isolated clean checkout was backed up and restored on 2026-12-01. All 12 inventoried tables matched their row counts and digests, including two candidates, 11 preference events, two feedback entries, 255 canonical jobs, six recommendation runs with archived evidence, and two persisted evaluation reports. The archive remained local and ignored by Git.
