"""Independently recalculate ranking metrics from the frozen labels and returned IDs."""

import argparse
import itertools
import json
import math
import re
import statistics
from hashlib import sha256
from pathlib import Path


def read(path):
    return json.loads(path.read_text(encoding="utf-8"))


def dcg(grades):
    return math.fsum(math.expm1(grade * math.log(2)) / (math.log1p(rank) / math.log(2))
                     for rank, grade in enumerate(grades, 1))


def average(values):
    defined = [value for value in values if value is not None]
    return statistics.mean(defined) if defined else None


def verify(report_path, suite_path, catalogue_path):
    report = read(report_path)
    suite = read(suite_path)
    catalogue = read(catalogue_path)
    digest = sha256((suite_path.read_text(encoding="utf-8") + catalogue_path.read_text(encoding="utf-8")).encode()).hexdigest()
    assert report["datasetDigest"] == digest and report["datasetVersion"] == suite["version"]
    truth = {case["id"]: case["expected"] for case in suite["cases"] if case["category"] == "RANKING" and case["split"] == report["split"]}
    catalogue_ids = {job["sourceId"] for job in catalogue} - {"S-exact-copy"}
    k = report["k"]
    rows = {}
    for case in report["cases"]:
        labels = truth[case["id"]]
        grades = labels["grades"]
        rejected, unresolved = set(labels["rejected"]), set(labels["uncertain"])
        matched = re.fullmatch(r"(\d+) relevant and (\d+) violations in (\d+) returned:\s*(.*)", case["actual"])
        assert matched, case
        order = matched[4].split()
        assert len(order) == len(set(order)) == int(matched[3]) <= k
        assert set(order) <= catalogue_ids and set(grades) <= catalogue_ids - rejected - unresolved
        result_grades = [grades.get(job, 0) for job in order]
        hits = sum(grade > 0 for grade in result_grades)
        violations = len(rejected.intersection(order))
        assert (hits, violations) == (int(matched[1]), int(matched[2]))
        ideal = dcg(sorted(grades.values(), reverse=True)[:k])
        actual = dcg(result_grades)
        first = next((rank for rank, grade in enumerate(result_grades, 1) if grade > 0), None)
        row = dict(catalogue=len(catalogue_ids), eligible=len(catalogue_ids - rejected - unresolved),
                   relevantEligible=len(grades), allCatalogueRelevance=None, fullRetrievalCount=None,
                   returned=len(order), relevantReturned=hits, irrelevantReturned=len(order)-hits,
                   labelledRejected=len(rejected), labelledUncertain=len(unresolved),
                   returnedRejected=violations, returnedUncertain=len(unresolved.intersection(order)),
                   ceiling=min(k, len(grades))/k, achievedFraction=hits/min(k, len(grades)) if grades else None,
                   order=order, grades=result_grades, actualDcg=actual, idealDcg=ideal)
        row["metrics"] = dict(precisionAtK=hits/k, precisionReturned=hits/len(order) if order else None,
                              recallAtK=hits/len(grades) if grades else None, ndcgAtK=actual/ideal if ideal else None,
                              mrr=(1/first if first else 0) if grades else None, coverage=len(order)/k,
                              relevantCoverage=float(hits > 0) if grades else None, emptyResultRate=float(not order),
                              hardViolationRate=violations/len(order) if order else None)
        configurations = rows.setdefault(case["configuration"], {})
        assert case["id"] not in configurations
        configurations[case["id"]] = row

    verified = {}
    for aggregate in report["metrics"]:
        mode = aggregate["configuration"]
        assert rows[mode].keys() == truth.keys()
        measured = list(rows[mode].values())
        verified[mode] = {metric: average(row["metrics"][metric] for row in measured) for metric in measured[0]["metrics"]}
        for metric, value in verified[mode].items():
            expected = aggregate[metric]
            assert expected is value or math.isclose(value, expected, abs_tol=1e-12), (mode, metric, value, expected)

    a, b = rows["KEYWORD"], rows["HYBRID"]
    paired = {case: b[case]["metrics"]["precisionAtK"] - a[case]["metrics"]["precisionAtK"] for case in truth}
    differences = [value for value in paired.values() if abs(value) > 1e-12]
    observed = abs(math.fsum(differences))
    permutation = average(float(abs(math.fsum(sign * delta for sign, delta in zip(signs, differences))) >= observed - 1e-12)
                          for signs in itertools.product((-1, 1), repeat=len(differences)))
    return dict(source=report_path.name, datasetDigest=digest, aggregates=verified, perPersona=rows,
                ceiling=average(row["ceiling"] for row in b.values()), pairedDelta=paired,
                pairedStandardDeviation=statistics.stdev(paired.values()), pairedSignFlipPValue=permutation)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("report", type=Path)
    parser.add_argument("--suite", type=Path, default=Path("datasets/evaluation/suite-v1.json"))
    parser.add_argument("--catalogue", type=Path, default=Path("datasets/jobs.json"))
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()
    result = verify(args.report, args.suite, args.catalogue)
    args.output.parent.mkdir(parents=True, exist_ok=True)
    args.output.write_text(json.dumps(result, indent=2) + "\n", encoding="utf-8")
