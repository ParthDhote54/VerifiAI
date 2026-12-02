from math import log2
from pathlib import Path

import pytest

from app.evaluation_metrics import duplicate_metrics, field_metrics, latency_metrics, rank_metrics
from app.evaluations import Configuration, EvaluationInput, Metrics, comparisons, findings


def test_ranked_metrics_distinguish_top_k_from_returned_and_use_graded_gain():
    actual = rank_metrics(["irrelevant", "moderate", "ideal"], {"moderate": 1, "ideal": 2, "other": 1}, 5, {"irrelevant"})
    assert actual["precisionAtK"] == 2 / 5
    assert actual["precisionReturned"] == 2 / 3
    assert actual["recallAtK"] == 2 / 3
    assert actual["ndcgAtK"] == pytest.approx((1 / log2(3) + 3 / 2) / (3 + 1 / log2(3) + 1 / 2))
    assert actual["mrr"] == 0.5
    assert actual["hardViolationRate"] == 1 / 3


def test_empty_and_zero_relevance_are_reported_independently():
    empty = rank_metrics([], {"relevant": 2}, 10)
    assert (empty["recallAtK"], empty["ndcgAtK"], empty["mrr"]) == (0, 0, 0)
    assert (empty["precisionReturned"], empty["hardViolationRate"], empty["emptyResultRate"]) == (None, None, 1)
    impossible = rank_metrics(["job"], {}, 10)
    assert (impossible["recallAtK"], impossible["ndcgAtK"], impossible["relevantCoverage"]) == (None, None, None)
    with pytest.raises(ValueError, match="unique"):
        rank_metrics(["job", "job"], {"job": 1}, 10)


def test_field_match_counts_and_nearest_rank_latency():
    assert field_metrics(["ROLE", "ROLE", "LOCATION"], ["ROLE", "COMPANY"]) == (0.5, 1 / 3)
    assert duplicate_metrics([(True, True), (True, False), (False, True)]) == (0.5, 0.5)
    assert latency_metrics([1, 2, 3, 4, 5]) == (3, 5)
    assert latency_metrics([]) == (None, None)


def sample():
    return EvaluationInput(datasetVersion="elip-eval-v1", datasetDigest="a" * 64, datasetType="synthetic", metricVersion="ranking-v1",
                           split="held-out", codeVersion="c4b3dad", startedAt="2026-12-01T10:00:00Z",
                           completedAt="2026-12-01T10:01:00Z", status="SUCCEEDED", scenarioCount=1, k=10, repeats=1,
                           warmup=True, embeddingModel="demo:hash:384", rankingProfiles={}, rankingParameters={},
                           metrics=[Metrics(configuration=Configuration.HYBRID, precisionAtK=0.6, hardViolationRate=0, errorRate=0)],
                           auxiliary={}, cases=[dict(id="case-1", category="DECISION", outcome="PASS", expected="REJECTED", actual="REJECTED")])


def test_comparison_flags_critical_and_ranking_regressions_without_inventing_failures():
    previous = sample()
    current = previous.model_copy(update={"metrics": [previous.metrics[0].model_copy(update={"precisionAtK": 0.52, "hardViolationRate": 0.01})],
                                         "cases": [previous.cases[0].model_copy(update={"outcome": "FAIL", "actual": "ACCEPTED"})]})
    assert {result.id for result in comparisons(current, previous)} == {"precisionAtK", "hardViolationRate", "case-1"}
    assert findings(current)[0].id == "case-1"
    assert not comparisons(previous, previous)
    partial = current.model_copy(update={"status": "PARTIAL"})
    assert [result.id for result in comparisons(partial, previous)] == ["case-1"]
    assert not comparisons(previous, partial)


@pytest.mark.parametrize("failure", ["response-error", "missing-configuration", "changed-configuration"])
def test_a_failed_ranking_repeat_cannot_contribute_metrics(monkeypatch, failure):
    monkeypatch.syspath_prepend(str(Path(__file__).resolve().parents[2] / "scripts"))
    from evaluate import Evaluation

    monkeypatch.setattr(Evaluation, "_freeze", lambda self, catalogue: ([], {}))
    profile = dict(id="audit", experienceYears=0, rules=[], skills=[])
    suite = Evaluation(None, dict(asOf="2026-12-01T10:00:00Z", personas=[profile]), [], 10, 2, False, ["KEYWORD"])
    rank = dict(configuration="KEYWORD", jobs=["only"], embeddingModel="model", rankingProfile="profile",
                rankingParameters={}, latencyMs=2, retrievalMs=1)
    first = dict(rankings=[rank], decisions={"only": dict(claims=1, unsupportedClaims=0)})
    followup = dict(rankings=[] if failure == "missing-configuration" else [rank | {"rankingParameters": {"threshold": .5}}],
                    decisions=first["decisions"])
    predictions = iter((first, followup))

    def predict(*args):
        prediction = next(predictions)
        if failure == "response-error" and prediction is followup:
            raise ValueError("Synthetic failure")
        return prediction

    monkeypatch.setattr(suite, "_predict", predict)
    suite.execute([dict(id="audit", category="RANKING", persona="audit", expected=dict(grades={"only": 1}, rejected=[]))])
    measured, = suite.metrics()
    assert measured["errorRate"] == 1 and measured["medianLatencyMs"] is None and "precisionAtK" not in measured
    assert suite.cases[0]["outcome"] == "ERROR"
