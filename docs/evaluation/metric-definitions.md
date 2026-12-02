# Evaluation metrics

- **Precision@K** divides relevant top-K hits by K. Returned precision divides relevant hits by the number returned. Coverage is returned slots divided by K. Report all three when fewer than K results are available.
- **Recall@K** divides relevant hits by all relevant labelled jobs. Cases with zero relevant labels carry no recall denominator. NDCG discounts relevant jobs by log rank and divides by ideal DCG. MRR is the reciprocal rank of the first relevant result. Empty-result rate is the proportion of scenarios returning no results.
- **Hard violation rate** is the fraction of returned jobs with at least one known failed mandatory condition. Incorrect accept/reject, missing-field decisions and conditional correctness use expected outcomes in the critical fixtures.
- **Preference indicators** use typed fields, operations, negative and conditional outcomes, versioned sequence retention and ambiguity expectations. Provider accuracy remains separate from deterministic parser behavior.
- **Evidence** checks whether each generated factual claim has the canonical reference and exact snapshot version. The suite also changes evidence and checks rejection. One candidate-only feedback reason describes a recorded action without implying a job fact.
- **Operational indicators** include retrieval and business wall time, median and nearest-rank P95, error rate, and tagged execution mode. Local BGE tests incur no OpenAI requests. Live provider usage and costs remain unavailable without authorized measurement.

Ranking comparisons use identical catalogue hashes, as-of time, profiles, labels, eligibility prefilter and K. `FINAL_VALIDATED` measures authoritative acceptance separately. Aggregates are case-macro averages. Latency describes a single machine and workload.
