"""Capture two read-only replay snapshots from an isolated, seeded synthetic instance."""
import argparse
import json
from pathlib import Path
from urllib.parse import urlsplit

from demo import Api, JAVA_MESSAGE, get_profile, reset_preferences, run, send
from local_env import ROOT, read_env


def capture(api, state, message, examples):
    archived = run(api, limit=100)
    groups = {"accepted": "ACCEPTED", "needsVerification": "NEEDS_VERIFICATION", "rejected": "REJECTED"}
    sample = []
    for source, expected in examples.items():
        for group, outcome in groups.items():
            match = next((item for item in archived["result"][group]
                          if item["job"]["details"]["source"]["externalId"] == source), None)
            if match is None:
                continue
            assert outcome == expected and match["job"]["details"]["source"]["synthetic"], (source, outcome)
            sample.append(dict(title=match["job"]["details"]["originalTitle"], source=source, outcome=outcome,
                               claims=match["explanation"]["claims"], summary=match["explanation"]["summary"]))
            break
        else:
            raise ValueError("Synthetic demonstration job is missing: " + source)
    return archived, dict(message=message, rules=state["rules"], preferenceVersion=state["version"],
                          recordedAt=archived["createdAt"], embeddingModel=archived["result"]["embeddingModel"],
                          counts={group: len(archived["result"][group]) for group in groups}, jobs=sample)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--url", required=True)
    parser.add_argument("--env-file", required=True, type=Path)
    parser.add_argument("--output", required=True, type=Path)
    args = parser.parse_args()
    url = urlsplit(args.url)
    if url.scheme != "http" or url.hostname != "127.0.0.1" or url.port in {None, 8080, 5173}:
        parser.error("Use a separate synthetic stack on a dedicated loopback port")
    env = read_env(args.env_file)
    api = Api(args.url, "candidate", env["VERIFIAI_CANDIDATE_PASSWORD"])
    profile = get_profile(api, "Synthetic Java and FDE candidate", ["Java", "Spring Boot", "SQL"])
    initial = send(api, reset_preferences(api), JAVA_MESSAGE)
    assert not initial["clarifications"]
    first, before = capture(api, initial, JAVA_MESSAGE, {"S-backend": "ACCEPTED", "S-senior": "REJECTED",
                            "S-undisclosed": "NEEDS_VERIFICATION", "S-service-low": "REJECTED"})
    message = "Now require Pune only."
    revised = send(api, initial, message)
    assert revised["version"] == initial["version"] + 1 and not revised["clarifications"]
    _, after = capture(api, revised, message, {"S-pune": "ACCEPTED", "S-backend": "REJECTED"})
    assert api.request("GET", f"/api/v1/recommendations/runs/{first['id']}") == first
    report = json.loads((ROOT / "docs/audit/raw/patched-held-out.json").read_text(encoding="utf-8"))
    kept = ("configuration", "precisionAtK", "recallAtK", "ndcgAtK", "hardViolationRate")
    payload = dict(profile=dict(skills=profile["skills"], experienceYears=profile["experienceYears"]),
                   provider=Api(args.url).request("GET", "/api/v1/about")["preferenceMode"], before=before, after=after,
                   benchmark=dict(cohort=report["scenarioCount"], digest=report["datasetDigest"], commit=report["codeVersion"],
                                  metrics=[{key: row[key] for key in kept} for row in report["metrics"]]))
    args.output.write_text(json.dumps(payload, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print("Captured two synthetic runs and verified the original archived result stayed intact")
