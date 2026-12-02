# Ranking experiments

| Configuration | Change being measured |
| --- | --- |
| `KEYWORD` | PostgreSQL full-text rank |
| `SEMANTIC` | Cosine similarity to BGE embeddings in semantic mode. Token vectors in offline demo mode. |
| `HYBRID` | Reciprocal rank fusion plus original overlap, preference and freshness weights |
| `HYBRID_IMPROVED` | Same fused search and catalogue with a separated exact preferred-role feature |
| `VALIDATED` | Role-aware candidate ordering with Spring accepting only fully resolved decisions |

Run calibration before held-out. Keep catalogue, scope, K, role and skill rubric and as-of timestamp fixed. Export individual results so it is possible to locate off-target results and unsuccessful cases. The measured result decides deployment defaults. No second embedding model or cross-encoder was added. [Measured comparisons](benchmark-results.md)
