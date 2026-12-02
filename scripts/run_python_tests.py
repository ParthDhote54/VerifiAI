"""Run Python tests, optionally connecting to the Compose pgvector test port."""
import argparse
from os import environ
from subprocess import run
from sys import executable
from urllib.parse import quote

from local_env import ROOT, read_env


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--postgres", action="store_true")
    parser.add_argument("--live", action="store_true")
    args = parser.parse_args()
    env = environ.copy()
    if args.postgres or args.live:
        values = read_env()
        if args.postgres:
            password = quote(values["VERIFIAI_INTELLIGENCE_DB_PASSWORD"], safe="")
            port = env.get("VERIFIAI_TEST_DB_PORT", "55487")
            env["VERIFIAI_TEST_DATABASE_URL"] = f"postgresql+psycopg://intelligence_service:{password}@127.0.0.1:{port}/verifiai"
        if args.live:
            env.update({key: value for key, value in values.items() if value})
            env["VERIFIAI_RUN_LIVE_TESTS"] = "1"
            env["VERIFIAI_DATABASE_URL"] = env.get("VERIFIAI_TEST_DATABASE_URL", "postgresql+psycopg://unused@127.0.0.1:1/verifiai")
            env["VERIFIAI_PREFERENCE_PROVIDER"] = "openai"
    raise SystemExit(run([executable, "-m", "pytest", "-q"], cwd=ROOT / "ai-service-python", env=env, check=False).returncode)


if __name__ == "__main__":
    main()
