"""Backup PostgreSQL and verify the archive in an isolated Compose project."""
import argparse
import json
import re
from pathlib import Path
from secrets import token_hex
from subprocess import run

from local_env import ROOT


def compose(project, *args, **kwargs):
    return run(["docker", "compose", "-p", project, *args], cwd=ROOT, check=True, **kwargs)


def psql(project, database, sql):
    return compose(project, "exec", "-T", "database", "psql", "-U", "postgres", "-d", database,
                   "-v", "ON_ERROR_STOP=1", "-At", "-c", sql, capture_output=True, text=True).stdout.strip()


def inventory(project, database):
    tables = psql(project, database, """
        SELECT table_schema || '.' || table_name FROM information_schema.tables
        WHERE table_schema IN ('business', 'intelligence') AND table_type = 'BASE TABLE' ORDER BY 1
        """).splitlines()
    if not {"business.candidate", "business.recommendation_run", "intelligence.job_embedding"} <= set(tables):
        raise ValueError("Expected VerifiAI tables are missing")
    result = {}
    for table in tables:
        if not re.fullmatch(r"[a-z_]+\.[a-z_]+", table):
            raise ValueError("Unexpected table identifier")
        query = f"""SELECT count(*), md5(coalesce(string_agg(digest, ',' ORDER BY digest), ''))
                    FROM (SELECT md5(to_jsonb(entry)::text) digest FROM {table} entry) hashes"""
        count, digest = psql(project, database, query).split("|")
        result[table] = {"count": int(count), "digest": digest}
    return result


def backup(project, archive, manifest):
    archive.parent.mkdir(parents=True, exist_ok=True)
    expected = inventory(project, "verifiai")
    with archive.open("xb") as stream:
        compose(project, "exec", "-T", "database", "pg_dump", "-U", "postgres", "-d", "verifiai", "-Fc", stdout=stream)
    if inventory(project, "verifiai") != expected:
        raise RuntimeError("Tables changed during the backup. Run again while writes are quiesced")
    with manifest.open("x", encoding="utf-8") as stream:
        json.dump(expected, stream, indent=2)
    print(f"Backup inventory recorded for {len(expected)} tables")


def verify(archive, manifest):
    expected = json.loads(manifest.read_text(encoding="utf-8"))
    project = "verifiai-restore-" + token_hex(6)
    database = "verify_restore"
    try:
        compose(project, "up", "-d", "--wait", "database")
        compose(project, "exec", "-T", "database", "createdb", "-U", "postgres", "-T", "template0", database)
        with archive.open("rb") as stream:
            compose(project, "exec", "-T", "database", "pg_restore", "-U", "postgres", "-d", database, "--exit-on-error", stdin=stream)
        restored = inventory(project, database)
        if restored != expected:
            raise ValueError("Restored row inventories differ from the backup manifest")
        print(json.dumps({name: item["count"] for name, item in restored.items()}, indent=2))
        print("Restored row counts and digests match all inventoried tables")
    finally:
        compose(project, "down", "--volumes")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("operation", choices=("backup", "verify"))
    parser.add_argument("archive", type=Path)
    parser.add_argument("--project", default="verifiai", help="Source Compose project for backup")
    args = parser.parse_args()
    manifest = args.archive.with_suffix(args.archive.suffix + ".json")
    if args.operation == "backup":
        backup(args.project, args.archive, manifest)
    else:
        verify(args.archive, manifest)


if __name__ == "__main__":
    main()
