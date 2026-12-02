# Independent challenge and engineering corrections

The archived challenge was independently specified with AI assistance and used synthetic cases. Human adjudication was outside its scope. It checks typed preference changes and authoritative business outcomes. Separate ranking fixtures check top-five recovery and the handling of mandatory failures and missing compensation.

| Check | Observed baseline | Observed after corrections |
| --- | --- | --- |
| Independent decisions and preferences | 11/19. Six preference cases and two eligibility cases failed | 19/19 |
| Cold semantic model | First-case failures across all five ranking configurations | Startup warms the local model before reporting ready |
| Held-out comparison | A partial prior run produced a misleading stored regression flag | A successful replay used a comparable reference scope |
| Frozen critical suite | 110 passed, 53 backed claims and 14 combined tampering checks | The same counts reproduced on the corrected implementation |

Preference corrections cover conditional pay follow-ups, negated employment rules, multiple numbers in one instruction, and time-limited ambiguity. Eligibility corrections cover future-dated postings and declared but disputed remote geography. These targeted corrections were checked against the original frozen ranking labels, which remained unchanged. Ranked results still depend on catalogue completeness and the fixture's relevance rubric.

- [Earlier challenge output](raw/rc1-challenges.json)
- [Corrected challenge output](../testing/product-evidence/challenges.json)
- [Challenge runner](run_challenges.py) and [ranking fixture](challenge-rankings.json)
- [Combined 140-case results](../testing/product-evidence/all.json)
- [Held-out result and comparison limitations](../evaluation/benchmark-results.md)
- [Independent ranking recomputation](recalculate_ranking.py)
- [Synthetic restore evidence](../testing/product-evidence/database-restore.json) and [index recovery evidence](../testing/product-evidence/index-recovery.json)
