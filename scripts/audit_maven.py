"""Audit resolved Maven runtime coordinates against the public OSV database."""
import argparse
import json
from pathlib import Path
from urllib.request import Request, urlopen


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("inventory", type=Path, help="Maven dependency:list output")
    args = parser.parse_args()
    coordinates = set()
    for line in args.inventory.read_text(encoding="utf-8-sig").splitlines():
        token = line.strip().partition(" ")[0].split(":")
        if len(token) in (5, 6) and token[-1] in {"compile", "runtime", "provided"}:
            coordinates.add((":".join(token[:2]), token[-2]))
    if not coordinates:
        parser.error("The inventory contains no resolved Maven coordinates")
    packages = sorted(coordinates)
    queries = [{"package": {"ecosystem": "Maven", "name": name}, "version": version} for name, version in packages]
    request = Request("https://api.osv.dev/v1/querybatch", data=json.dumps({"queries": queries}).encode(),
                      headers={"Content-Type": "application/json"}, method="POST")
    with urlopen(request, timeout=30) as response:
        results = json.load(response)["results"]
    findings = {f"{name}:{version}": [entry["id"] for entry in row.get("vulns", [])]
                for (name, version), row in zip(packages, results, strict=True) if row.get("vulns")}
    print(json.dumps({"resolvedPackages": len(packages), "findings": findings}, indent=2))
    raise SystemExit(int(bool(findings)))


if __name__ == "__main__":
    main()
