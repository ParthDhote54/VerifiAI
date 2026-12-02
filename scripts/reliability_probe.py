"""Exercise dependency failures on a named isolated local Compose stack."""
import argparse
import json
from http.cookiejar import CookieJar
from subprocess import run as command
from time import monotonic, sleep
from urllib.parse import urlsplit
from urllib.error import HTTPError
from urllib.request import HTTPCookieProcessor, Request, build_opener

from demo import Api, run
from local_env import ROOT, read_env


def compose(project, *args):
    command(["docker", "compose", "-p", project, *args], cwd=ROOT, check=True)


def ready(api):
    deadline = monotonic() + 60
    while monotonic() < deadline:
        try:
            if api.request("GET", "/actuator/health/readiness", status=(200, 503))["status"] == "UP":
                return
        except OSError:
            pass
        sleep(1)
    raise RuntimeError("Business readiness did not recover within 60 seconds")


def verify_login_outage(url, password):
    opener = build_opener(HTTPCookieProcessor(CookieJar()))
    with opener.open(url + "/api/v1/auth/csrf", timeout=15) as response:
        token = json.load(response)
    request = Request(url + "/api/v1/auth/login", data=json.dumps({"username": "candidate", "password": password}).encode(),
                      headers={"Content-Type": "application/json", token["headerName"]: token["token"]})
    try:
        with opener.open(request, timeout=15):
            raise AssertionError("Sign-in succeeded with the database stopped")
    except HTTPError as response:
        with response:
            assert response.code == 503 and json.load(response)["code"] == "DATABASE_UNAVAILABLE"


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--project", required=True)
    parser.add_argument("--url", required=True)
    args = parser.parse_args()
    if not args.project.startswith("verifiai-") or urlsplit(args.url).hostname not in {"localhost", "127.0.0.1", "::1"}:
        parser.error("Use an isolated verifiai-* project with a local HTTP address")
    password = read_env()["VERIFIAI_CANDIDATE_PASSWORD"]
    api = Api(args.url, "candidate", password)
    public = Api(args.url)
    first = run(api, limit=10)
    path = f"/api/v1/recommendations/runs/{first['id']}"
    before = api.request("GET", "/api/v1/preferences")
    try:
        compose(args.project, "stop", "intelligence")
        started = monotonic()
        result = api.request("POST", "/api/v1/preferences/messages", {"expectedVersion": before["version"], "message": "Prefer Mumbai"}, (503, 504))
        assert result["code"] in {"AI_UNAVAILABLE", "AI_TIMEOUT"} and monotonic() - started < 35
        assert api.request("GET", "/api/v1/preferences") == before
        failed = api.request("POST", "/api/v1/recommendations/runs", {"mode": "HYBRID", "limit": 10}, 201)
        assert failed["status"] == "FAILED" and failed["errorCode"] in {"AI_UNAVAILABLE", "AI_TIMEOUT"}
        assert api.request("GET", f"/api/v1/recommendations/runs/{failed['id']}")["status"] == "FAILED"
    finally:
        compose(args.project, "start", "--wait", "--wait-timeout", "90", "intelligence")
    print("AI outage preserved preferences and recorded a terminal failure")

    try:
        compose(args.project, "stop", "database")
        assert api.request("GET", "/api/v1/preferences", status=503)["code"] == "DATABASE_UNAVAILABLE"
        verify_login_outage(args.url, password)
        assert public.request("GET", "/actuator/health/readiness", status=503)["status"] == "DOWN"
    finally:
        compose(args.project, "start", "--wait", "--wait-timeout", "90", "database")
    ready(public)
    compose(args.project, "start", "--wait", "--wait-timeout", "90", "intelligence")
    assert api.request("GET", path) == first
    run(api, limit=10)
    print("Database outage returned 503 for Basic and session sign-in, and the saved decision survived recovery")

    started = monotonic()
    compose(args.project, "restart", "business")
    ready(public)
    assert api.request("GET", path) == first
    print(f"Business restart reached readiness in {monotonic() - started:.2f} seconds including Docker overhead")


if __name__ == "__main__":
    main()
