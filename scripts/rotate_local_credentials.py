"""Rotate generated Compose credentials in place and back up PostgreSQL first."""

import argparse
from base64 import b64encode
from hashlib import pbkdf2_hmac, sha256
from hmac import digest
from http.client import HTTPConnection
from pathlib import Path
import re
from secrets import token_bytes, token_hex
from subprocess import run
from time import time_ns

from local_env import ROOT, read_env


ROLE_KEYS = {
    "postgres": "VERIFIAI_DB_ADMIN_PASSWORD",
    "business_service": "VERIFIAI_BUSINESS_DB_PASSWORD",
    "intelligence_service": "VERIFIAI_INTELLIGENCE_DB_PASSWORD",
}
AUTH_KEYS = {
    "candidate": "VERIFIAI_CANDIDATE_PASSWORD",
    "candidate2": "VERIFIAI_SECOND_CANDIDATE_PASSWORD",
    "catalogue-admin": "VERIFIAI_ADMIN_PASSWORD",
}
KEYS = (*ROLE_KEYS.values(), *AUTH_KEYS.values(), "VERIFIAI_SERVICE_TOKEN")


def verifier(password):
    salt = token_bytes(16)
    base = pbkdf2_hmac("sha256", password.encode("utf-8"), salt, 4096)
    stored = sha256(digest(base, b"Client Key", "sha256")).digest()
    server = digest(base, b"Server Key", "sha256")
    encoded = [b64encode(value).decode("ascii") for value in (salt, stored, server)]
    return f"SCRAM-SHA-256$4096:{encoded[0]}${encoded[1]}:{encoded[2]}"


def check_http(port, user, password, path):
    with_connection = HTTPConnection("127.0.0.1", port, timeout=12)
    try:
        basic = b64encode(f"{user}:{password}".encode()).decode("ascii")
        with_connection.request("GET", path, headers={"Authorization": "Basic " + basic})
        with with_connection.getresponse() as response:
            if response.status != 200:
                raise RuntimeError(f"Credential verification failed for {user} over the local API (HTTP {response.status})")
    finally:
        with_connection.close()


def rotate(checkout, project, overlays):
    env_file = checkout / ".env"
    pending = checkout / ".env.rotation"
    old_text = env_file.read_text(encoding="utf-8")
    old = read_env(env_file)
    if pending.exists() or any(not re.fullmatch(r"[a-f0-9]{48}", old.get(key, "")) for key in KEYS):
        raise ValueError("Rotation expects generated local credentials and no pending recovery file")
    port = int(old.get("VERIFIAI_PORT", "8080"))
    flags = ["docker", "compose", "-p", project, "-f", "docker-compose.yml"]
    for overlay in overlays:
        flags.extend(("-f", str(overlay)))

    def compose(*args, **options):
        return run([*flags, *args], cwd=checkout, check=True, **options)

    def database_check(values):
        for role, key in ROLE_KEYS.items():
            # psql gets the password over stdin, apart from the shell and Docker command arguments.
            compose("exec", "-T", "database", "sh", "-c",
                    'IFS= read -r PGPASSWORD; export PGPASSWORD; exec psql -X -qAt -h database -U "$1" -d verifiai -c "SELECT 1"',
                    "verify", role, input=(values[key] + "\n").encode(), capture_output=True)

    def alter_roles(values):
        sql = "BEGIN;\n" + "\n".join(f"ALTER ROLE {role} PASSWORD '{verifier(values[key])}';" for role, key in ROLE_KEYS.items()) + "\nCOMMIT;\n"
        compose("exec", "-T", "database", "psql", "-X", "-q", "-U", "postgres", "-d", "verifiai",
                "-v", "ON_ERROR_STOP=1", input=sql.encode(), capture_output=True)

    def services_check(values):
        database_check(values)
        for user, key in AUTH_KEYS.items():
            check_http(port, user, values[key], "/api/v1/jobs?size=1")
        check_http(port, "catalogue-admin", values[AUTH_KEYS["catalogue-admin"]], "/api/v1/evaluations/runs?limit=1")

    # Detect configuration drift before taking down or updating a persistent stack.
    services_check(old)
    new = {**old, **{key: token_hex(24) for key in KEYS}}
    new_text = re.sub(r"(?m)^([A-Z][A-Z0-9_]*)=(.*)$", lambda match: (
        f"{match[1]}={new[match[1]]}" if match[1] in KEYS else match[0]), old_text)
    backup = checkout / "backups" / f"pre-rotation-{project}-{time_ns()}.dump"
    backup.parent.mkdir(exist_ok=True)
    restarted = False
    roles_changed = False
    config_changed = False
    with pending.open("x", encoding="utf-8") as stream:
        stream.write(new_text)
    try:
        compose("stop", "frontend", "business", "intelligence")
        restarted = True
        with backup.open("xb") as stream:
            compose("exec", "-T", "database", "pg_dump", "-Fc", "-U", "postgres", "-d", "verifiai", stdout=stream)
        with backup.open("rb") as stream:
            compose("exec", "-T", "database", "pg_restore", "--list", stdin=stream, capture_output=True)
        alter_roles(new)
        roles_changed = True
        pending.replace(env_file)
        config_changed = True
        compose("up", "-d", "--no-build", "--wait", "--wait-timeout", "200")
        services_check(new)
    except Exception:
        # Keep the original environment and database synchronized on a recoverable failure.
        if roles_changed:
            compose("up", "-d", "--no-build", "--wait", "database")
            alter_roles(old)
        if config_changed:
            pending.write_text(old_text, encoding="utf-8")
            pending.replace(env_file)
        else:
            pending.unlink(missing_ok=True)
        if restarted:
            compose("up", "-d", "--no-build", "--wait", "--wait-timeout", "200")
        raise
    print(f"Rotated {len(KEYS)} generated credentials and verified database roles, candidate accounts, admin and intelligence")
    print("Backup retained at " + str(backup))


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--project", required=True)
    parser.add_argument("--checkout", type=Path, default=ROOT)
    parser.add_argument("--overlay", action="append", default=[])
    args = parser.parse_args()
    if not re.fullmatch(r"verifiai(?:-[a-z0-9-]+)?", args.project):
        parser.error("Specify the exact local VerifiAI Compose project")
    rotate(args.checkout.resolve(), args.project, args.overlay)
