# VerifiAI evaluation results

Executed on December 1, 2026 against the local Compose stack. The frozen source contains 256 listings and 255 canonical opportunities. The 14 held-out profiles were separated from the eight calibration profiles. Each ranking configuration used the same candidate input, job references, labels, as-of timestamp and pool of jobs without a known mandatory failure. Each held-out profile had one warm-up and three measured repeats at K=10. The experiment used BGE Small English 1.5, 384 dimensions, in PostgreSQL 15.18 and pgvector 0.8.2. The host ran Windows with 12 logical AMD64 CPUs and about 7.4 GiB available to Docker. The raw reports record the exact dataset digest, code state, model identifier, ranking profile and weights. [Held-out result](held-out-results.json) · [Calibration result](calibration-results.json) · [Correction record](../audit/public-engineering-audit.md)

## Held-out ranking comparison

| Profile | P@10 | Recall@10 | NDCG@10 | MRR | Coverage | Median/P95 ranking latency |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| PostgreSQL keyword | 27.86% | 95.76% | 0.9440 | 1.0000 | 96.43% | 37.5/80 ms |
| BGE cosine | 25.00% | 89.52% | 0.7001 | 0.7394 | 100% | 53.5/101 ms |
| Existing hybrid | 28.57% | 96.36% | 0.9581 | 1.0000 | 100% | 55/118 ms |
| Role-aware hybrid experiment | 28.57% | 96.36% | 0.9581 | 1.0000 | 100% | 54/142 ms |
| Validated experiment pipeline | 28.57% | 96.36% | 0.9755 | 1.0000 | 92.14% | 54/142 ms |

The final evaluated pipeline improved on keyword-only P@10 by **0.71 percentage points** (**2.56% relative**) and NDCG@10 by **3.15 percentage points** (**3.33% relative**). Compared with existing hybrid, P@10 and recall held steady. NDCG rose **1.74 percentage points** (**1.82% relative**) after requiring fully resolved eligibility. Precision among returned jobs increased from 28.57% to 30.77%, while coverage fell from 100% to 92.14%. One of 14 cases returned no accepted opportunities. Ranking comparisons isolated the validator's incremental effect by using the same common input pool before the final check.

The role-aware experiment used 80% of the existing score plus 20% for an exact structured preferred-role match. One held-out case had a different top-ten ordering and aggregate retrieval quality tied the original. Eight calibration cases also tied the original on P@10 and NDCG. The application retains existing hybrid as its default. This experiment leaves an explicit, reproducible record for later work with a broader catalogue.

The 14 held-out profiles included three with zero relevant labelled jobs and 13 with fewer than ten. The exact oracle ceiling for macro P@10 is **29.29%** on this fixture. The proposed 85% target requires a catalogue with enough eligible relevant jobs across the held-out cohort. Conditional recall, NDCG, MRR and returned-result coverage give more context for the sparse cases. Ranking transport error, known hard-constraint violation and unsupported evidence-reference rates were zero for all five configurations in this run. Zero observed errors here bounds the claim to these synthetic cases.

Ranking latency includes the Java evaluation predictor’s common index cache checks plus the per-configuration proposal. Retrieval latency comes from FastAPI. The final row shares the role-aware proposal latency because it uses that order and then filters through the recorded authoritative outcomes. Full candidate HTTP and run timings are reported separately. [Operational performance](../testing/performance-report.md)

## Previously reported two-persona cohort

| Persona | Phase 4 verified hybrid P@10 / R@10 | Release compatibility hybrid P@10 / R@10 | Median business latency, baseline rerun / release |
| --- | ---: | ---: | ---: |
| Java Backend/FDE | 50% / 83.3% | 50% / 83.3% | 77 / 77 ms |
| Python Applied AI | 80% / 100% | 80% / 100% | 167 / 100 ms |

Both keyword and BGE semantic precision reproduced at 30% / 30% for Java and 30% / 60% for Python. The release retained the original hybrid P@10 and recall on both personas. The latency figures are local warm-run observations under host load. The expanded held-out cohort changes persona mix and labels, so its P@10 cannot be subtracted from the two-persona results as a ranking effect. [Phase 4 reproduction](../testing/phase4-reproduced.json) · [Release compatibility cohort](../testing/release-historical-cohort.json)

The Java development experiment replayed the equivalent profile with the new common eligibility pool. The validated result recovered the sixth eligible relevant job. P@10 went from 50% to 60%, a 10 percentage-point gain and 20% relative gain, while recall reached 100% from 83.3%. Five unresolved but role-relevant jobs occupied the preliminary top ten. The structured role feature alone left that order unchanged. [Development error analysis](error-analysis.md) · [Raw development measurements](development-results.json)

## Reproduction

```powershell
.\.venv\Scripts\python.exe scripts/evaluate.py --split calibration --output build/calibration-results.json
.\.venv\Scripts\python.exe scripts/evaluate.py --split held-out --repeats 3 --publish --output build/held-out-results.json
.\.venv\Scripts\python.exe scripts/evaluate.py --split critical --publish --assert-critical --output build/critical-results.json
```

Use the semantic Compose override for BGE results. The default Compose stack uses deterministic token embeddings and preserves the same regression assertions without model downloads or provider credentials.
