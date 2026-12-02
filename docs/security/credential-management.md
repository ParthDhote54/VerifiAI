# Credential management

Generate `.env` with `python scripts/local_env.py`. Current local Compose credentials are generated as 24 random bytes per password or service token and represented in hex. The template contains placeholders. Avoid printing Compose's resolved configuration. Use `docker compose config --quiet` to validate it. The OpenAI key is an independently authorized provider secret and is not managed by this rotator.

The rotator preflights actual database passwords through the Docker network and verifies the local seeded and admin API credentials. It stops write-capable services, saves a protected local `pg_dump -Fc` and verifies that `pg_restore` can read its catalogue. It updates the three role verifiers in one transaction, replaces `.env` atomically, and recreates the application against existing volumes. It then verifies every role, both candidates, administrator access and Spring-to-Python authentication. Recoverable errors trigger rollback to the previous consistent configuration. [Rotation script](../../scripts/rotate_local_credentials.py)

```powershell
python scripts/rotate_local_credentials.py --project your-local-project --overlay scripts/compose.semantic.yml
```

Pass the overlays for the running project. The command writes a backup under ignored `backups/`. Keep backup and environment files in storage accessible only to operators. If the process is interrupted and `.env.rotation` remains, preserve both files and keep the app quiesced until you reconcile the database roles and environment. A database archive alone does not carry the currently effective role passwords. [Backup runbook](../operations/backup-restore.md)
