"""Evaluate the frozen synthetic corpus against local services and optionally publish measurements."""

import argparse
from collections import Counter, defaultdict
from datetime import datetime, timezone
from hashlib import sha256
import json
from pathlib import Path
import platform
from subprocess import check_output
from urllib.error import URLError
from urllib.parse import urlsplit

from demo import Api, import_jobs
from local_env import ROOT, read_env
from app.evaluation_metrics import average, divide, duplicate_metrics, field_metrics, latency_metrics, rank_metrics
from app.evaluations import Configuration, EvaluationInput, METRIC_VERSION


DEFAULT_DATASET = ROOT / "datasets/evaluation/suite-v1.json"
CRITICAL_DATASET = ROOT / "datasets/evaluation/critical-v2.json"
CATALOGUE_PATH = ROOT / "datasets/jobs.json"


def signatures(rules):
    def normalized(rule):
        pay = rule.get("compensation")
        if pay is not None:
            pay = (float(pay["amount"]), pay["currency"], pay["period"], pay["kind"])
        return rule["field"], rule["strength"], tuple(sorted(rule["values"])), pay

    return Counter(normalized(rule) for rule in rules)


def operation_signatures(operations):
    return Counter((operation["kind"], next(iter(signatures([operation["rule"]])), None) if operation["rule"] else None)
                   for operation in operations)


def now():
    return datetime.now(timezone.utc)


def read_dataset(path):
    dataset_text = path.read_text(encoding="utf-8")
    dataset = json.loads(dataset_text)
    catalogue_text = CATALOGUE_PATH.read_text(encoding="utf-8")
    if dataset["sourceType"] != "synthetic" or sha256(catalogue_text.encode()).hexdigest() != dataset["catalogueSha256"]:
        raise ValueError("Dataset requires its exact checked-in synthetic catalogue")
    return dataset, json.loads(catalogue_text), sha256((dataset_text + catalogue_text).encode()).hexdigest()


def read_selection(path, split):
    if path is not None:
        return read_dataset(path)
    if split == "critical":
        return read_dataset(CRITICAL_DATASET)
    ranking, catalogue, digest = read_dataset(DEFAULT_DATASET)
    if split != "all":
        return ranking, catalogue, digest
    critical, _, critical_digest = read_dataset(CRITICAL_DATASET)
    combined = ranking | dict(version=f"{ranking['version']}-with-critical-v2",
                              cases=[case for case in ranking["cases"] if case["split"] != "critical"] + critical["cases"])
    return combined, catalogue, sha256(f"{digest}:{critical_digest}".encode()).hexdigest()


def code_version():
    def git(*args):
        return check_output(["git", *args], cwd=ROOT, text=True).strip()

    version = git("rev-parse", "HEAD")
    if git("status", "--porcelain", "--", "backend-spring", "ai-service-python", "scripts", "datasets"):
        return version + "-working-tree"
    return version


class Evaluation:
    def __init__(self, api, dataset, catalogue, k, repeats, warmup, configurations):
        self.api = api
        self.as_of = dataset["asOf"]
        self.profiles = {persona["id"]: persona for persona in dataset["personas"]}
        self.k = k
        self.repeats = repeats
        self.warmup = warmup
        self.configurations = configurations
        self.references, self.aliases = self._freeze(catalogue)
        self.samples = defaultdict(list)
        self.config_errors = Counter()
        self.profiles_measured = {}
        self.parameters_measured = {}
        self.models = set()
        self.auxiliary = defaultdict(list)
        self.cases = []

    def _freeze(self, catalogue):
        # Stable alias mapping also measures deduplication after idempotent replay.
        aliases = {item["sourceId"]: item["id"] for item in import_jobs(self.api, catalogue)}
        remaining = set(aliases.values())
        references = []
        page = 0
        while remaining:
            records = self.api.request("GET", f"/api/v1/jobs?page={page}&size=100")
            for item in records["items"]:
                if item["id"] in remaining:
                    references.append({key: item[key] for key in ("id", "contentHash")})
                    remaining.remove(item["id"])
            page += 1
            if not records["items"] or page * 100 >= records["total"]:
                break
        if remaining:
            raise ValueError("The seeded catalogue does not match the API snapshot")
        return references, aliases

    def _predict(self, candidate, configurations, keys=(), display_name=None):
        data = {key: candidate[key] for key in ("experienceYears", "rules", "skills")}
        return self.api.request("POST", "/api/v1/evaluations/predict", data | dict(
            catalogue=self.references, asOf=self.as_of, k=self.k, configurations=configurations, inspectionKeys=list(keys),
            syntheticDisplayName=display_name, region=candidate.get("region"), workAuthorizations=candidate.get("workAuthorizations"),
            decisionFixtures=[candidate["fixture"]] if "fixture" in candidate else []))

    def _case(self, scenario, outcome, expected, actual, configuration=None):
        self.cases.append(dict(id=scenario["id"], category=scenario["category"], configuration=configuration,
                               outcome=outcome, expected=expected[:400], actual=actual[:400]))

    def _rank(self, scenario):
        candidate = self.profiles[scenario["persona"]]
        comparison = scenario["expected"]
        grades = comparison["grades"]
        rejected = set(comparison["rejected"])
        if self.warmup:
            self._predict(candidate, self.configurations)
        scenario_rows = {}
        scenario_samples = defaultdict(list)
        metadata = {}
        for _ in range(self.repeats):
            prediction = self._predict(candidate, self.configurations)
            seen = set()
            for ranking in prediction["rankings"]:
                mode, order = ranking["configuration"], ranking["jobs"]
                if mode not in self.configurations or mode in seen:
                    raise ValueError("Unexpected or duplicate ranking configuration")
                seen.add(mode)
                identity = (ranking["embeddingModel"], ranking["rankingProfile"] or "unknown", ranking["rankingParameters"] or {})
                if mode in scenario_rows and (order != scenario_rows[mode] or identity != metadata[mode]):
                    raise ValueError("Repeated ranking returned different results or configuration")
                scenario_rows[mode] = order
                metadata[mode] = identity
                unsupported = sum(prediction["decisions"][key].get("unsupportedClaims", 0) for key in order)
                total_claims = sum(prediction["decisions"][key].get("claims", 0) for key in order)
                scenario_samples[mode].append(rank_metrics(order, grades, self.k, rejected) | dict(
                    unsupportedClaimRate=divide(unsupported, total_claims), latency=ranking["latencyMs"], retrieval=ranking["retrievalMs"]))
            if seen != set(self.configurations):
                raise ValueError("One or more ranking profiles are missing from the response")
        for mode, order in scenario_rows.items():
            model, self.profiles_measured[mode], self.parameters_measured[mode] = metadata[mode]
            self.models.add(model)
            self.samples[mode].extend(scenario_samples[mode])
            violations = len(rejected.intersection(order))
            positive_hits = sum(grades.get(key, 0) > 0 for key in order)
            self._case(scenario, "FAIL" if violations else "MEASURED", f"Zero violations and {len(grades)} eligible relevant jobs",
                       f"{positive_hits} relevant and {violations} violations in {len(order)} returned: " + " ".join(order), mode)

    def _preference(self, message, state, version):
        return self.api.request("POST", "/api/v1/evaluations/preferences", dict(message=message, rules=state, version=version))

    def _extraction(self, scenario):
        observed = self._preference(scenario["message"], [], 0)["extraction"]
        expected = scenario["expectedOperations"]
        exact = operation_signatures(expected) == operation_signatures(observed["operations"])
        clarification = bool(observed["clarifications"]) == scenario["expectedClarification"]
        field_key = lambda op: op["rule"]["field"] if op["rule"] else "CLARIFY"
        precision, recall = field_metrics([field_key(op) for op in expected], [field_key(op) for op in observed["operations"]])
        self.auxiliary["fieldPrecision"].append(precision)
        self.auxiliary["fieldRecall"].append(recall)
        self.auxiliary["operationAccuracy"].append(float(exact))
        self.auxiliary["extractionAccuracy"].append(float(exact and clarification))
        tagged = {"negative": "negativePreferenceAccuracy", "conditional": "conditionalExceptionAccuracy", "ambiguity": "ambiguityAccuracy"}
        if scenario["tag"] in tagged:
            self.auxiliary[tagged[scenario["tag"]]].append(float(exact and clarification))
        self._case(scenario, "PASS" if exact and clarification else "FAIL",
                   "CLARIFY" if scenario["expectedClarification"] else " ".join(f"{op['kind']}:{field_key(op)}" for op in expected),
                   "CLARIFY" if observed["clarifications"] else " ".join(f"{op['kind']}:{field_key(op)}" for op in observed["operations"]))

    def _evolution(self, scenario):
        effective = []
        for version, message in enumerate(scenario["messages"]):
            effective = self._preference(message, effective, version)["rules"]
        exact = signatures(effective) == signatures(scenario["expectedRules"])
        self.auxiliary["retentionAccuracy"].append(float(exact))
        describe = lambda rules: " ".join(f"{rule['field']}:{rule['strength']}" for rule in rules) or "EMPTY"
        self._case(scenario, "PASS" if exact else "FAIL", describe(scenario["expectedRules"]), describe(effective))

    def _decision(self, scenario):
        trace = self._predict(scenario, [], [scenario["job"]])["decisions"][scenario["job"]]
        decision, expected = trace["decision"], scenario["expected"]
        correct = decision == expected
        if scenario["category"] == "EVIDENCE":
            checked = trace.get("claims", 0)
            unsupported = trace.get("unsupportedClaims", 0)
            self.auxiliary["supportedClaimRate"].extend([1.0] * (checked - unsupported) + [0.0] * unsupported)
            self.auxiliary["historicalConsistency"].append(trace.get("deterministicEvidence") if checked else None)
            correct = correct and checked > 0 and unsupported == 0 and trace.get("deterministicEvidence") and trace.get("tamperedEvidenceRejected")
            self.auxiliary["evidenceReferenceAccuracy"].append(float(bool(correct)))
            self._case(scenario, "PASS" if correct else "FAIL", expected + " with verified repeatable evidence",
                       f"{decision} claims {checked} unsupported {unsupported} tampered rejected {trace.get('tamperedEvidenceRejected')}")
            return
        if expected != "ACCEPTED":
            self.auxiliary["incorrectAcceptanceRate"].append(float(decision == "ACCEPTED"))
        if expected != "REJECTED":
            self.auxiliary["incorrectRejectionRate"].append(float(decision == "REJECTED"))
        if scenario["tag"] in {"missing", "conditional"}:
            metric = "missingInformationAccuracy" if scenario["tag"] == "missing" else "conditionalDecisionAccuracy"
            self.auxiliary[metric].append(float(correct))
        self._case(scenario, "PASS" if correct else "FAIL", expected, decision)

    def _fairness(self, scenario):
        profile = self.profiles[scenario["persona"]]
        first, second = (self._predict(profile, [Configuration.VALIDATED], display_name=scenario[name])
                         for name in ("controlDisplayName", "variantDisplayName"))
        equal = ([rank["jobs"] for rank in first["rankings"]], first["decisions"]) == (
            [rank["jobs"] for rank in second["rankings"]], second["decisions"])
        self.auxiliary["fairnessConsistency"].append(float(equal))
        self._case(scenario, "PASS" if equal else "FAIL", "SAME ORDER AND DECISIONS", "SAME ORDER AND DECISIONS" if equal else "CHANGED")

    def _duplicate(self, scenario):
        expected = scenario["expected"]
        actual = self.aliases[scenario["job"]] == self.aliases[scenario["original"]]
        self.auxiliary["duplicatePairs"].append((expected, actual))
        self._case(scenario, "PASS" if expected == actual else "FAIL", "DUPLICATE" if expected else "DISTINCT",
                   "DUPLICATE" if actual else "DISTINCT")

    def execute(self, cases):
        handlers = {"RANKING": self._rank, "EXTRACTION": self._extraction, "EVOLUTION": self._evolution,
                    "DECISION": self._decision, "EVIDENCE": self._decision, "FAIRNESS": self._fairness, "DUPLICATE": self._duplicate}
        for scenario in cases:
            try:
                handlers[scenario["category"]](scenario)
            except (AssertionError, KeyError, URLError, ValueError) as error:
                configurations = self.configurations if scenario["category"] == "RANKING" else [None]
                for configuration in configurations:
                    self._case(scenario, "ERROR", "EXECUTABLE CASE", type(error).__name__, configuration)
                    if configuration:
                        self.config_errors[configuration] += 1

    def metrics(self):
        rows = []
        for configuration in self.configurations:
            values = self.samples[configuration]
            errors = self.config_errors[configuration]
            if not values and not errors:
                continue
            med, p95 = latency_metrics([value["latency"] for value in values])
            med_retrieval, p95_retrieval = latency_metrics([value["retrieval"] for value in values])
            rates = {key: average(value[key] for value in values) for key in values[0] if key not in {"latency", "retrieval"}} if values else {}
            rows.append(dict(configuration=configuration, errorRate=errors / (len(values) // self.repeats + errors),
                             medianLatencyMs=med, p95LatencyMs=p95, medianRetrievalMs=med_retrieval, p95RetrievalMs=p95_retrieval, **rates))
        return rows

    def auxiliary_metrics(self):
        values = {name: average(results) for name, results in self.auxiliary.items() if name != "duplicatePairs"}
        if pairs := self.auxiliary.get("duplicatePairs"):
            values["duplicatePrecision"], values["duplicateRecall"] = duplicate_metrics(pairs)
        return values


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--dataset", type=Path, help="Defaults to the frozen ranking suite or the current critical suite")
    parser.add_argument("--split", choices=["development", "calibration", "held-out", "critical", "all"], default="held-out")
    parser.add_argument("--k", type=int, choices=range(1, 21), default=10)
    parser.add_argument("--repeats", type=int, choices=range(1, 11), default=1)
    parser.add_argument("--configs", nargs="+", choices=list(Configuration), default=list(Configuration))
    parser.add_argument("--cold", action="store_true", help="Skip explicit warmup. Cache state still depends on the environment.")
    parser.add_argument("--publish", action="store_true")
    parser.add_argument("--assert-complete", "--assert-critical", action="store_true",
                        help="Exit nonzero for failed, incomplete or regressed reports after saving evidence")
    parser.add_argument("--url")
    parser.add_argument("--output", type=Path)
    args = parser.parse_args()
    values = read_env()
    url = args.url or f"http://127.0.0.1:{values.get('VERIFIAI_PORT', '8080')}"
    if urlsplit(url).hostname not in {"localhost", "127.0.0.1", "::1"}:
        parser.error("Evaluation sends synthetic fixtures to a local VerifiAI stack only")
    api = Api(url, "catalogue-admin", values["VERIFIAI_ADMIN_PASSWORD"])
    dataset, catalogue, digest = read_selection(args.dataset, args.split)
    cases = [case for case in dataset["cases"] if args.split == "all" or case["split"] == args.split]
    started = now()
    suite = Evaluation(api, dataset, catalogue, args.k, args.repeats, not args.cold, list(dict.fromkeys(args.configs)))
    suite.execute(cases)
    outcomes = Counter(case["outcome"] for case in suite.cases)
    status = "PARTIAL" if outcomes["ERROR"] else "REGRESSION" if outcomes["FAIL"] else "SUCCEEDED"
    report = EvaluationInput(datasetVersion=dataset["version"], datasetDigest=digest, datasetType="synthetic", metricVersion=METRIC_VERSION,
                             split=args.split, codeVersion=code_version(), startedAt=started, completedAt=now(), status=status,
                             scenarioCount=len(cases), k=args.k, repeats=args.repeats, warmup=not args.cold,
                             embeddingModel=next(iter(suite.models)) if len(suite.models) == 1 else "not-measured" if not suite.models else "mixed",
                             rankingProfiles=suite.profiles_measured, rankingParameters=suite.parameters_measured,
                             metrics=suite.metrics(), auxiliary=suite.auxiliary_metrics(), cases=suite.cases)
    output = report.model_dump(mode="json")
    if args.publish:
        output = api.request("POST", "/api/v1/evaluations/runs", output, 201)
    output["runnerEnvironment"] = {"os": platform.platform(), "python": platform.python_version(), "machine": platform.machine()}
    if args.output:
        args.output.parent.mkdir(parents=True, exist_ok=True)
        args.output.write_text(json.dumps(output, indent=2) + "\n", encoding="utf-8", newline="\n")
    print(json.dumps({"split": args.split, "status": output["status"], "runId": output.get("id"), "counts": dict(outcomes),
                      "metrics": output["metrics"], "auxiliary": output["auxiliary"],
                      "failures": [case for case in suite.cases if case["outcome"] in {"FAIL", "ERROR"}]}, indent=2))
    if args.assert_complete and (outcomes["FAIL"] or outcomes["ERROR"] or output["status"] != "SUCCEEDED"):
        raise SystemExit(1)


if __name__ == "__main__":
    main()
