# Recommendation decision policy

Spring Boot owns `eligibility-v3`. The ranker receives searchable job snapshots after Spring has evaluated their conditions. The decision policy rejects future postings and marks disputed remote-region eligibility on hybrid listings for verification. Ranking scores order proposals, and the decision policy controls which proposals can be shown as accepted. A job can have a high preliminary score and a failed required check.

| Check state | Meaning |
| --- | --- |
| `PASS` | Recorded inputs establish that the check is satisfied. |
| `FAIL` | Recorded inputs establish that the check fails. |
| `UNKNOWN` | A required input is missing, inconsistent, ambiguous, or incomparable. |
| `NOT_APPLICABLE` | The condition does not apply to the posting. |

A required failure makes the decision `REJECTED`. In the absence of a failure, any required unknown makes it `NEEDS_VERIFICATION`. Remaining decisions are `ACCEPTED`. Preferred constraints have individual results and are eligible for ranking signals. Conditional company exclusions first check the recorded company type, then apply the relevant compensation threshold. Company types outside the condition return `NOT_APPLICABLE`.

| Input | Treatment |
| --- | --- |
| Compensation | Monthly and annual amounts are normalized by multiplying the monthly amount by 12. The pay kind and currency must match. The guaranteed floor passes when it meets the preference. An upper bound below the preference fails. An overlapping range remains unknown because the offer may be below the preference. Discordant period, currency, pay kind, or range order is marked disputed. |
| Experience | Minimum and maximum experience are compared with candidate years. Unspecified minimums remain unknown. When a supplier explicitly marks the requirements as preferred, they are soft checks. Reversed bounds are recorded as a conflict. |
| Employment and role | Strong job taxonomy and stated preference groups are compared directly. A title naming an internship against a submitted full-time classification is recorded as disputed. Raw descriptions cannot resolve structured conflicts. |
| Work location and authorization | Job work mode and candidate preferences are compared separately from eligible regions. A list of allowed remote regions is enforced against the candidate's declared region. An explicit empty region list means unrestricted. A required remote option with no disclosed region eligibility remains unknown. Where a posting supplies an authorization list, a match must be present in the candidate's voluntary work authorization codes. |
| Skills | A supply-side `requiredSkills` list requires all listed skills. Candidate preference groups are alternatives, consistent with other explicit rule groups. Optional listing skills remain ranking inputs. |
| Freshness and expiry | Explicit expiry on or before the start of the run is a failure. A lapsed source verification date is unknown until refreshed. Posting age without a source deadline is a ranking input. |
| Duplicate sources | Confirmed duplicate source aliases are collapsed under a canonical job before ranking. Source collisions with different facts remain distinct and inspectable. Candidate feedback can suppress a single canonical job by ID. |

Run startup archives the candidate ID, profile and preference versions, professional fields, effective rules, job snapshot copies and hashes, suppression IDs, requested mode and limit, and validation and explanation policy versions. Ranking results record the embedding model and ranking profile and parameters returned by FastAPI, including retrieval weights. The latest effective preference event can record the configured model that proposed its operations. The application reads previous results from their original snapshots when listings, preferences, or models change.

The reference catalogue is bounded at 1,000 records per run. The inspector exposes recommendations and verification and rejection decisions recorded in the run. It preserves the preliminary position from the ranker where available and the final position for accepted results. A job placed below the accepted output limit may exist only in the run's input snapshot.
