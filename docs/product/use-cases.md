# Use cases

| Actor | Scenario | Result |
| --- | --- | --- |
| Candidate | Create an owned profile, add Java or Python skills, then describe career preferences | Effective state records typed preferences and a versioned event. Ambiguity produces a clarification without a write. |
| Candidate | Prefer Bengaluru, switch to Pune, remove the location restriction | New snapshots reflect only the requested changes. Earlier runs retain the original version. |
| Catalogue administrator | Import normalized opportunities, repeat the import, and import the same listing from another source | Stable source IDs and fingerprints prevent accidental insertion. Potential duplicates remain distinct. |
| Candidate | Require an internship and monthly stipend, exclude service companies unless sufficiently paid | Eligible roles rank first. Unknown pay appears in verification, low pay and ineligible jobs in rejected results. |
| Candidate | Query the run after an AI failure | The owned run exposes a failed status with a stable error code and can be rerun explicitly. |
