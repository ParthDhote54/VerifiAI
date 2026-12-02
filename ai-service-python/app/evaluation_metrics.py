"""Deterministic metrics with explicit treatment of missing and zero-relevance cases."""

from collections import Counter
from math import ceil, log2
from statistics import mean, median


def divide(numerator, denominator):
    return numerator / denominator if denominator else None


def average(values):
    known = [value for value in values if value is not None]
    return mean(known) if known else None


def rank_metrics(ranked, grades, k, rejected=()):
    if k < 1 or len(ranked) != len(set(ranked)):
        raise ValueError("Ranking requires unique results and a positive K")
    order = ranked[:k]
    actual = [grades.get(job, 0) for job in order]
    positives = sum(grade > 0 for grade in grades.values())
    hits = sum(grade > 0 for grade in actual)
    first = next((position for position, grade in enumerate(actual, start=1) if grade > 0), None)
    ideal = sorted(grades.values(), reverse=True)[:k]

    def dcg(sequence):
        return sum((2**grade - 1) / log2(rank + 1) for rank, grade in enumerate(sequence, start=1))

    return {
        "precisionAtK": hits / k,
        "precisionReturned": divide(hits, len(order)),
        "recallAtK": divide(hits, positives),
        "ndcgAtK": divide(dcg(actual), dcg(ideal)),
        "mrr": (1 / first if first else 0.0) if positives else None,
        "coverage": len(order) / k,
        "relevantCoverage": float(hits > 0) if positives else None,
        "emptyResultRate": float(not order),
        "hardViolationRate": divide(sum(job in rejected for job in order), len(order)),
    }


def latency_metrics(samples):
    if not samples:
        return None, None
    return median(samples), sorted(samples)[ceil(0.95 * len(samples)) - 1]


def field_metrics(expected, actual):
    target, predicted = Counter(expected), Counter(actual)
    true_positive = (target & predicted).total()
    return divide(true_positive, predicted.total()), divide(true_positive, target.total())


def duplicate_metrics(predictions):
    hits = sum(expected and actual for expected, actual in predictions)
    return divide(hits, sum(actual for _, actual in predictions)), divide(hits, sum(expected for expected, _ in predictions))
