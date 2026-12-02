"""Measure bounded recommendation traffic against an empty synthetic Compose stack."""
import argparse
import json
import math
from concurrent.futures import ThreadPoolExecutor
from datetime import date
from pathlib import Path
from statistics import median
from time import perf_counter
from urllib.parse import urlsplit

from demo import Api, JAVA_MESSAGE, get_profile, import_jobs, reset_preferences, send
from generate_catalogue import build
from local_env import read_env


def metrics(values):
    if not values:
        return None
    ordered = sorted(values)
    return {"medianMs": round(median(values), 2), "p95Ms": round(ordered[math.ceil(.95 * len(ordered)) - 1], 2)}


def execute(api):
    start = perf_counter()
    try:
        run = api.request("POST", "/api/v1/recommendations/runs", {"limit": 10, "mode": "HYBRID_IMPROVED"}, 201)
        if run["status"] != "SUCCEEDED":
            return {"error": run["errorCode"]}
        return {"httpMs": (perf_counter() - start) * 1000, "runMs": run["elapsedMs"], "retrievalMs": run["result"]["retrievalMs"]}
    except (AssertionError, OSError) as error:
        return {"error": type(error).__name__}


def summarize(samples):
    return {"samples": len(samples), "errors": [sample["error"] for sample in samples if "error" in sample],
            **{name: metrics([sample[name] for sample in samples if name in sample]) for name in ("httpMs", "runMs", "retrievalMs")}}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--url", required=True)
    parser.add_argument("--iterations", type=int, choices=range(3, 11), default=8)
    parser.add_argument("--concurrency", type=int, choices=range(1, 5), default=3)
    parser.add_argument("--output", type=Path)
    args = parser.parse_args()
    if urlsplit(args.url).hostname not in {"localhost", "127.0.0.1", "::1"}:
        parser.error("Performance measurements are restricted to a local synthetic stack")
    settings = read_env()
    admin = Api(args.url, "catalogue-admin", settings["VERIFIAI_ADMIN_PASSWORD"])
    candidate = Api(args.url, "candidate", settings["VERIFIAI_CANDIDATE_PASSWORD"])
    if admin.request("GET", "/api/v1/jobs?size=1")["total"]:
        parser.error("Use an empty isolated Compose project for the synthetic workload")
    get_profile(candidate, "Synthetic benchmark candidate", ["Java", "Spring Boot", "SQL"])
    send(candidate, reset_preferences(candidate), JAVA_MESSAGE)
    seed, _ = build(date.today())
    new_jobs = [template | {"company": f"Synthetic employer {index:04d}", "sourceId": f"performance-{index:04d}",
                            "sourceUrl": f"https://jobs.example.invalid/performance-{index:04d}"}
                for index, template in enumerate((seed * 4)[:745], start=256)]
    experiments = []
    for incoming in (seed, new_jobs):
        start = perf_counter()
        import_jobs(admin, incoming)
        ingestion = (perf_counter() - start) * 1000
        count = admin.request("GET", "/api/v1/jobs?size=1")["total"]
        cold_index = execute(candidate)
        sequential = [execute(candidate) for _ in range(args.iterations)]
        with ThreadPoolExecutor(max_workers=args.concurrency) as pool:
            concurrent = list(pool.map(lambda _: execute(candidate), range(args.iterations)))
        experiments.append({"catalogueSize": count, "importedListings": len(incoming), "importMs": round(ingestion, 2),
                            "firstRunAfterIngestion": cold_index, "sequential": summarize(sequential), "concurrent": summarize(concurrent)})
    result = {"concurrency": args.concurrency, "settings": Api(args.url).request("GET", "/api/v1/about"), "experiments": experiments}
    report = json.dumps(result, indent=2)
    if args.output:
        args.output.write_text(report + "\n", encoding="utf-8", newline="\n")
    print(report)
    if any("error" in item["firstRunAfterIngestion"] or item["sequential"]["errors"] or item["concurrent"]["errors"] for item in experiments):
        raise SystemExit(1)


if __name__ == "__main__":
    main()
