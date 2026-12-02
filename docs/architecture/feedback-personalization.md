# Feedback and personalization

Candidate feedback anchors to an owned run, the job ID and its immutable content hash. It records category, intent scope, note, preference version, timestamp, and client idempotency key. A composite database foreign key prevents attaching a feedback record to another candidate's run. A later catalogue edit leaves the original snapshot and feedback intact.

The job scope records job-specific feedback. An active `NOT_INTERESTED` with this scope suppresses that one canonical job in subsequent runs. Comparable jobs still rank using their normal signals. Withdrawal lifts that signal and leaves the feedback event in history. Repeated feedback with an existing key returns its result. Reusing the key with different input returns 409.

The preference scope requires explicitly selecting the scope, providing a note, and matching the currently effective preference version. FastAPI proposes a typed update using the submitted note and current rules. Spring rechecks the version under the candidate lock and commits the preference event and feedback as one transaction. Unresolved intent returns clarification with the same version. Correct persistent changes through the preference editor so history stays auditable.

Run creation takes a repeatable-read snapshot of active suppression IDs and preferences. Learned signals are limited to an explicit per-job action. Role, company and compensation requirements stay under candidate control.
