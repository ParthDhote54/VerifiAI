# Evaluation dataset

`elip-eval-2026-12-01-v1` pins the December 1 synthetic catalogue by SHA-256 and freezes decision time. It contains 30 distinct role and preference profiles and 125 originally labelled scenarios. Profiles cover backend, FDE, AI, data, general software, frontend, mobile-oriented search, location, compensation and employer preferences. The current critical suite, `elip-eval-2026-12-01-critical-v2`, preserves those profiles and extends the critical split from 95 to 110 cases. The current combined ranking and critical coverage is 140 unique labelled scenarios. Deliberate edge fixtures include stale and expired jobs, disputed fields, compensation ranges, remote geographic restrictions, work authorization, incomplete requirements and embedded instructions. The catalogue contains synthetic companies and job text.

| Split | Cases | Use |
| --- | ---: | --- |
| Development | 8 | Debug retrieval and labels |
| Calibration | 8 | Compare the structured preferred-role signal with the original hybrid |
| Held-out | 14 | Final ranking comparison on a separate persona cohort |
| Critical v2 | 110 | Exact outcomes for preference updates and retention, hard constraints, evidence tampering, duplicates and counterfactuals |

Ranking labels use the scripted job and persona rubric. Critical scenarios have explicit expected outputs encoded in the generator. These synthetic labels are rule-derived or fixture-authored, with no independent human adjudication. All candidate profiles and postings were created for this synthetic fixture. The original dataset identifiers are frozen provenance metadata. Relevance and eligibility are distinct judgement fields. Profiles may have fewer than ten useful results. Report coverage and returned precision so a strict top-ten denominator is interpretable.

Regenerate `datasets/evaluation/suite-v1.json` with `python scripts/generate_evaluation.py` or `datasets/evaluation/critical-v2.json` with `python scripts/generate_evaluation.py --critical-v2` while keeping the frozen catalogue intact. `scripts/evaluate.py --split critical` selects the current critical revision by default. The original fixture incorrectly treated a remote listing with undisclosed geography as a confirmed match for a remote-only requirement. Critical v2 requires verification for that listing and adds explicit in-region and out-of-region assertions. The held-out profiles and labels remain frozen. Treat reused held-out cases as development cases if their results inform a future ranking change. Preserve the old benchmark and build new holdout coverage before selecting that change.
