"""Run VerifiAI's synthetic end-to-end demo and optional retrieval benchmark."""

import argparse
import base64
from collections import Counter
import json
from pathlib import Path
from statistics import mean, median
from time import perf_counter
from urllib.error import HTTPError
from urllib.request import Request, urlopen

from local_env import ROOT, read_env


JAVA_MESSAGE = ("I want backend or Forward Deployed Engineering internships at product companies or funded startups. "
                "I require a minimum stipend of ₹25,000 per month. I am a fresher. I prefer Bengaluru, but remote work is also acceptable. "
                "Avoid service-based companies unless they offer at least ₹50,000 per month.")
PYTHON_MESSAGE = "I want AI or data engineering internships. I am a fresher. Remote work is preferred."


class Api:
    def __init__(self, url, username=None, password=None):
        self.url = url
        self.headers = {"X-Correlation-ID": "verifiai-demo"}
        if username and password:
            self.headers["Authorization"] = "Basic " + base64.b64encode(f"{username}:{password}".encode()).decode()

    def request(self, method, path, body=None, status=200):
        data = json.dumps(body, ensure_ascii=False).encode() if body is not None else None
        headers = self.headers | ({"Content-Type": "application/json"} if data is not None else {})
        request = Request(self.url + path, method=method, data=data, headers=headers)
        try:
            response = urlopen(request, timeout=250)
        except HTTPError as error:
            response = error
        with response:
            result = json.load(response)
            expected = (status,) if isinstance(status, int) else status
            assert response.status in expected, (method, path, response.status, result)
            return result


def get_profile(api, name, skills):
    profile = api.request("POST", "/api/v1/candidates", {"name": name, "experienceYears": 0, "skills": []}, (201, 409))
    if "id" not in profile:
        profile = api.request("GET", "/api/v1/candidates/me")
    target = {"name": name, "experienceYears": 0, "skills": skills}
    if profile["skills"] != sorted(skill.lower() for skill in skills) or profile["experienceYears"] != 0:
        profile = api.request("PUT", f"/api/v1/candidates/{profile['id']}", {"version": profile["version"], "profile": target})
    return profile


def reset_preferences(api):
    current = api.request("GET", "/api/v1/preferences")
    operations = [{"kind": "REMOVE", "evidence": "Reset local demo preferences",
                   "rule": rule | {"values": [], "compensation": None}} for rule in current["rules"]]
    for index in range(0, len(operations), 24):
        current = api.request("POST", "/api/v1/preferences/operations",
                              {"expectedVersion": current["version"], "operations": operations[index:index + 24]})
    return current


def send(api, state, message):
    return api.request("POST", "/api/v1/preferences/messages", {"expectedVersion": state["version"], "message": message})


def import_jobs(api, records):
    results = []
    for index in range(0, len(records), 80):
        response = api.request("POST", "/api/v1/jobs/import", {"jobs": records[index:index + 80]})
        results.extend(response["items"])
    return results


def run(api, mode="HYBRID", limit=100):
    result = api.request("POST", "/api/v1/recommendations/runs", {"mode": mode, "limit": limit}, 201)
    assert result["status"] == "SUCCEEDED", result
    return result


def source_ids(result, classification):
    return {row["job"]["details"]["source"]["externalId"] for row in result["result"][classification]}


def verify_e2e(candidate, other, state):
    result = run(candidate)
    assert result["preferenceVersion"] == state["version"]
    assert {"S-backend", "S-service-high", "S-annual-stipend", "S-pune"} <= source_ids(result, "accepted")
    assert {"S-senior", "S-permanent", "S-service-low", "S-expired"} <= source_ids(result, "rejected")
    assert {"S-undisclosed", "S-service-unknown", "S-unknown-eligibility", "S-ctc", "S-unknown-company"} <= source_ids(result, "needsVerification")
    path = f"/api/v1/recommendations/runs/{result['id']}"
    other.request("GET", path, status=404)
    clarified = send(candidate, state, "Only Bengaluru or remote.")
    assert clarified["clarifications"] and clarified["version"] == state["version"]
    updated = send(candidate, state, "Now require Pune only.")
    assert not updated["clarifications"] and updated["version"] == state["version"] + 1, updated
    assert any(rule["field"] == "COMPENSATION" for rule in updated["rules"])
    updated_run = run(candidate)
    assert updated_run["preferenceVersion"] == updated["version"]
    assert "S-pune" in source_ids(updated_run, "accepted") and "S-backend" not in source_ids(updated_run, "accepted")
    assert candidate.request("GET", path)["result"] == result["result"]
    history = candidate.request("GET", "/api/v1/preferences/history")
    assert history["items"][0]["version"] == updated["version"]
    candidate.request("POST", "/api/v1/preferences/messages", {"expectedVersion": state["version"], "message": "Prefer Mumbai"}, 409)
    empty = candidate.request("POST", "/api/v1/preferences/operations", {"expectedVersion": updated["version"], "operations": [
        {"kind": "UPDATE", "evidence": "Demo unsupported location", "rule": {"field": "LOCATION", "strength": "REQUIRED",
                                                                           "values": ["fictional location"], "compensation": None}}]})
    assert empty["version"] == updated["version"] + 1 and not run(candidate)["result"]["accepted"]
    return {"initialAccepted": len(result["result"]["accepted"]), "needsVerification": len(result["result"]["needsVerification"]),
            "rejected": len(result["result"]["rejected"]), "puneAccepted": len(updated_run["result"]["accepted"]),
            "initialPreferenceVersion": state["version"], "punePreferenceVersion": updated["version"],
            "emptyAccepted": 0, "runId": result["id"], "embeddingModel": result["result"]["embeddingModel"]}


def benchmark(users, labels, ids, k, repeats):
    rows = []
    for persona, api in users.items():
        truth = labels[persona]
        relevant = sum(record["relevant"] for record in truth.values())
        for mode in ("KEYWORD", "SEMANTIC", "HYBRID"):
            run(api, mode, k)  # Warm indexing and the model before timing search.
            samples = []
            for _ in range(repeats):
                start = perf_counter()
                response = run(api, mode, k)
                elapsed = (perf_counter() - start) * 1000
                result = response["result"]
                proposed = [truth[ids[row["ref"]["id"]]] for row in result["preliminaryRanked"]]
                accepted = [truth[key] for key in source_ids(response, "accepted")]
                samples.append(dict(precision=sum(row["relevant"] for row in proposed) / k,
                                    recall=sum(row["relevant"] for row in proposed) / relevant,
                                    violation=sum(row["violation"] for row in proposed) / max(1, len(proposed)),
                                    acceptedViolation=sum(row["violation"] for row in accepted) / max(1, len(accepted)),
                                    retrievalMs=result["retrievalMs"], executionMs=response["elapsedMs"], httpMs=elapsed))
            rows.append(dict(persona=persona, mode=mode, embeddingModel=result["embeddingModel"], relevant=relevant,
                             precisionAtK=mean(item["precision"] for item in samples), recallAtK=mean(item["recall"] for item in samples),
                             hardViolationRate=mean(item["violation"] for item in samples),
                             acceptedViolationRate=mean(item["acceptedViolation"] for item in samples),
                             medianRetrievalMs=median(item["retrievalMs"] for item in samples),
                             medianExecutionMs=median(item["executionMs"] for item in samples),
                             medianHttpMs=round(median(item["httpMs"] for item in samples), 1)))
    return rows


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--benchmark", action="store_true")
    parser.add_argument("--skip-e2e", action="store_true")
    parser.add_argument("--url")
    parser.add_argument("--output", type=Path)
    args = parser.parse_args()
    env = read_env()
    url = args.url or f"http://127.0.0.1:{env.get('VERIFIAI_PORT', '8080')}"
    candidate = Api(url, "candidate", env["VERIFIAI_CANDIDATE_PASSWORD"])
    second = Api(url, "candidate2", env["VERIFIAI_SECOND_CANDIDATE_PASSWORD"])
    admin = Api(url, "catalogue-admin", env["VERIFIAI_ADMIN_PASSWORD"])
    anonymous = Api(url)
    assert anonymous.request("GET", "/actuator/health/readiness")["status"] == "UP"
    assert "/api/v1/preferences/messages" in anonymous.request("GET", "/v3/api-docs")["paths"]
    profile = get_profile(candidate, "Backend and FDE demo", ["Java", "Spring Boot"])
    get_profile(second, "Applied AI demo", ["Python"])
    second.request("GET", f"/api/v1/candidates/{profile['id']}", status=404)
    anonymous.request("GET", "/api/v1/preferences", status=401)
    candidate.request("POST", "/api/v1/jobs/import", {}, 403)
    starting = send(candidate, reset_preferences(candidate), JAVA_MESSAGE)
    assert not starting["clarifications"] and starting["version"] > 0, starting
    secondary = send(second, reset_preferences(second), PYTHON_MESSAGE)
    assert not secondary["clarifications"] and secondary["version"] > 0, secondary
    records = json.loads((ROOT / "datasets/jobs.json").read_text(encoding="utf-8"))
    labels = json.loads((ROOT / "datasets/smoke-labels.json").read_text(encoding="utf-8"))
    items = import_jobs(admin, records)
    replay = import_jobs(admin, records)
    initial_counts = Counter(item["status"] for item in items)
    aliases = {item["sourceId"]: item["id"] for item in items}
    assert aliases["S-backend"] == aliases["S-exact-copy"] and aliases["S-backend"] != aliases["S-potential-copy"]
    assert all(item["status"] == "REPLAY" for item in replay)
    assert candidate.request("GET", "/api/v1/jobs?size=1")["total"] == 255
    ids = {item["id"]: item["sourceId"] for item in items if item["sourceId"] != "S-exact-copy"}
    valid_classifications = [item for item in items if item["status"] in {"INSERTED", "CONFIRMED_DUPLICATE", "POTENTIAL_DUPLICATE"}]
    correct = sum(labels["duplicates"][item["sourceId"]] == ("DISTINCT" if item["status"] == "INSERTED" else item["status"])
                  for item in valid_classifications)
    report = dict(catalogueDate=labels["asOf"], imported=len(items), importCounts=initial_counts, replayCount=len(replay),
                  canonicalCount=len(ids), duplicateEvaluated=len(valid_classifications), duplicateCorrect=correct)
    if not args.skip_e2e:
        report["e2e"] = verify_e2e(candidate, second, starting)
        starting = send(candidate, reset_preferences(candidate), JAVA_MESSAGE)
        assert not starting["clarifications"]
    if args.benchmark:
        report["k"], report["timedRepeats"] = 10, 3
        report["benchmark"] = benchmark({"java-backend": candidate, "python-ai": second}, labels["personas"], ids, 10, 3)
    output = json.dumps(report, indent=2)
    if args.output:
        args.output.parent.mkdir(parents=True, exist_ok=True)
        args.output.write_text(output + "\n", encoding="utf-8", newline="\n")
    print(output)


if __name__ == "__main__":
    main()
