"""Verify grounded decisions and feedback on the local synthetic VerifiAI stack."""
import argparse
from uuid import uuid4

from demo import Api, JAVA_MESSAGE, get_profile, reset_preferences, run, send
from local_env import read_env


def locate(result, outcome, external_id):
    return next(entry for entry in result["result"][outcome] if entry["job"]["details"]["source"]["externalId"] == external_id)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--url")
    parser.add_argument("--require-evaluation", action="store_true")
    args = parser.parse_args()
    env = read_env()
    url = args.url or f"http://127.0.0.1:{env.get('VERIFIAI_PORT', '8080')}"
    api = Api(url, "candidate", env["VERIFIAI_CANDIDATE_PASSWORD"])
    other = Api(url, "candidate2", env["VERIFIAI_SECOND_CANDIDATE_PASSWORD"])
    get_profile(api, "Synthetic Java/FDE candidate", ["Java", "Spring Boot"])
    state = send(api, reset_preferences(api), JAVA_MESSAGE)
    assert not state["clarifications"]
    first = run(api, "HYBRID_IMPROVED")
    root = f"/api/v1/recommendations/runs/{first['id']}"
    examples = (("accepted", "S-backend", "ACCEPTED"), ("rejected", "S-senior", "REJECTED"),
                ("needsVerification", "S-undisclosed", "NEEDS_VERIFICATION"))
    for group, external, outcome in examples:
        entry = locate(first, group, external)
        decision_path = f"{root}/decisions/{entry['job']['id']}"
        inspector = api.request("GET", decision_path)
        assert inspector["decision"]["outcome"] == outcome and inspector["explanation"]["claims"]
        version = f"{entry['job']['contentHash']}@{entry['job']['updatedAt']}"
        assert all(ref["sourceVersion"] == version and ref["jobId"] == entry["job"]["id"]
                   for claim in inspector["explanation"]["claims"] for ref in claim["evidence"])
        assert inspector["context"]["validationVersion"] and inspector["preferenceVersion"] == state["version"]
        other.request("GET", decision_path, status=404)
        print(f"{external} {outcome} with exact-version evidence")

    selected = locate(first, "accepted", "S-backend")["job"]["id"]
    payload = {"runId": first["id"], "jobId": selected, "idempotencyKey": str(uuid4()), "category": "NOT_INTERESTED",
               "scope": "JOB", "note": "Exclude just this listing"}
    feedback = api.request("POST", "/api/v1/feedback", payload)
    try:
        assert api.request("POST", "/api/v1/feedback", payload)["id"] == feedback["id"]
        other.request("POST", "/api/v1/feedback", payload, 404)
        second = run(api, "HYBRID_IMPROVED")
        assert any(entry["job"]["id"] != selected for entry in second["result"]["accepted"])
        assert locate(second, "rejected", "S-backend")["decision"]["reasons"][0]["code"] == "FEEDBACK_JOB_SUPPRESSED"
        assert api.request("GET", root) == first
    finally:
        api.request("DELETE", f"/api/v1/feedback/{feedback['id']}")

    preference = {**payload, "idempotencyKey": str(uuid4()), "category": "UNWANTED_COMPANY_CATEGORY", "scope": "PREFERENCE",
                  "expectedPreferenceVersion": state["version"], "note": "Do not recommend service companies anymore."}
    changed = api.request("POST", "/api/v1/feedback", preference)["preferenceState"]
    assert changed["version"] == state["version"] + 1 and not changed["clarifications"]
    final = run(api, "HYBRID_IMPROVED")
    assert final["preferenceVersion"] == changed["version"]
    assert locate(final, "rejected", "S-service-high")
    assert api.request("GET", root) == first
    assert api.request("GET", "/api/v1/feedback")["total"] >= 2
    assert api.request("GET", "/api/v1/recommendations/runs")["total"] >= 3
    api.request("POST", "/api/v1/evaluations/runs", {}, 403)
    evaluation = api.request("GET", "/api/v1/evaluations/runs?limit=10")["items"]
    if args.require_evaluation:
        assert evaluation and any(row["metrics"] for row in evaluation)
    send(api, reset_preferences(api), JAVA_MESSAGE)
    print("Feedback replay, scope, withdrawal, preference correction, isolation and immutable history passed")
    print(f"Readable evaluation reports: {len(evaluation)}")


if __name__ == "__main__":
    main()
