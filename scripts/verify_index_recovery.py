"""Interrupt a real pgvector index write and verify recovery in the product test stack."""

import argparse
from hashlib import sha256
import json
from pathlib import Path
from subprocess import Popen, PIPE, run
from time import monotonic, sleep
from uuid import uuid4


PROJECT = "verifiai-product-check"
CLIENT = """
import json, os, sys
from urllib.error import HTTPError
from urllib.request import Request, urlopen
route, payload = json.load(sys.stdin)
request = Request('http://127.0.0.1:8000/internal/v1/' + route,
                  data=json.dumps(payload).encode(),
                  headers={'Authorization': 'Bearer ' + os.environ['VERIFIAI_SERVICE_TOKEN'], 'Content-Type': 'application/json'})
try:
    response = urlopen(request, timeout=45)
except HTTPError as error:
    response = error
with response:
    print(json.dumps([response.status, json.load(response)]))
"""


def verify(checkout):
    flags = ["docker", "compose", "-p", PROJECT]

    def compose(*parts):
        return [*flags, *parts]

    psql = compose("exec", "-T", "database", "psql", "-X", "-qAt", "-U", "postgres", "-d", "verifiai", "-v", "ON_ERROR_STOP=1")
    client = compose("exec", "-T", "intelligence", "python", "-c", CLIENT)

    def sql(query):
        return run([*psql, "-c", query], cwd=checkout, check=True, capture_output=True, text=True).stdout.strip()

    def call(route, body):
        return json.loads(run(client, cwd=checkout, input=json.dumps([route, body]), check=True, capture_output=True, text=True).stdout)

    documents = [{"id": str(uuid4()), "contentHash": sha256(f"isolated {i}".encode()).hexdigest(),
                  "text": f"Build Java APIs and review database schemas for product team {i}"} for i in range(4)]
    ids = ", ".join("'" + item["id"] + "'::uuid" for item in documents)
    count = "SELECT count(*) FROM intelligence.job_embedding WHERE job_id IN (" + ids + ")"
    request = {"jobs": documents}
    worker = None
    stopped = False
    with Popen(psql, cwd=checkout, stdin=PIPE, stdout=PIPE, stderr=PIPE, text=True) as lock:
        lock.stdin.write("BEGIN; LOCK TABLE intelligence.job_embedding IN SHARE MODE; SELECT 'LOCKED';\n")
        lock.stdin.flush()
        assert lock.stdout.readline().strip() == "LOCKED"
        try:
            worker = Popen(client, cwd=checkout, stdin=PIPE, stdout=PIPE, stderr=PIPE, text=True)
            worker.stdin.write(json.dumps(["jobs/index", request]))
            worker.stdin.close()
            deadline = monotonic() + 25
            while sql("SELECT count(*) FROM pg_stat_activity WHERE wait_event_type='Lock' AND query ILIKE '%INSERT INTO intelligence.job_embedding%'") == "0":
                if worker.poll() is not None or monotonic() >= deadline:
                    raise RuntimeError("Did not observe an indexing transaction blocked at INSERT")
                sleep(0.1)
            run(compose("stop", "-t", "0", "intelligence"), cwd=checkout, check=True)
            stopped = True
        finally:
            lock.stdin.write("ROLLBACK;\n\\q\n")
            lock.stdin.close()
            lock.wait(timeout=10)
            if stopped:
                run(compose("start", "--wait", "--wait-timeout", "120", "intelligence"), cwd=checkout, check=True)
            if worker is not None:
                worker.wait(timeout=20)

    assert worker.returncode != 0
    assert sql(count) == "0"
    first = call("jobs/index", request)
    repeated = call("jobs/index", request)
    assert first == [200, {"indexed": 4, "cached": 0}] and repeated == [200, {"indexed": 0, "cached": 4}]
    updated = documents[0] | {"contentHash": sha256(b"revised synthetic source").hexdigest(), "text": "Build Spring Boot HTTP services"}
    search = {"mode": "SEMANTIC", "query": "Spring Boot HTTP services", "limit": 1,
              "jobs": [{"ref": {key: updated[key] for key in ("id", "contentHash")}, "skillOverlap": 1,
                        "preferenceMatch": 1, "freshness": 1}]}
    stale = call("jobs/search", search)
    assert stale[0] == 409 and stale[1]["code"] == "INDEX_OUT_OF_DATE"
    assert call("jobs/index", {"jobs": [updated]}) == [200, {"indexed": 1, "cached": 0}]
    revised = call("jobs/search", search)
    assert revised[0] == 200 and revised[1]["ranked"][0]["ref"]["contentHash"] == updated["contentHash"]
    return dict(interruptedAt="blocked INSERT", partialRows=0, afterRetry=first[1], repeated=repeated[1],
                staleCode=stale[1]["code"], updatedVersionRetrieved=True, model=revised[1]["embeddingModel"])


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--checkout", required=True, type=Path)
    parser.add_argument("--output", required=True, type=Path)
    args = parser.parse_args()
    result = json.dumps(verify(args.checkout.resolve()), indent=2) + "\n"
    args.output.write_text(result, encoding="utf-8")
    print(result)
