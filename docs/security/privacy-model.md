# Privacy and position of trust

The backend stores local candidate account ownership, professional skills, experience, optional work region and authorization facts, typed preferences, evidence, feedback and immutable run snapshots. It avoids contact details, resumes and protected traits in ranking. API logs omit request bodies, Authorization values and candidate conversations.

For live preference extraction, OpenAI receives the current submitted text and may read a bounded typed snapshot. Earlier raw messages, login identity, database credentials and job text stay outside that path. Selecting OpenAI embeddings separately can send job description text and professional search terms. The default uses deterministic extraction and local vectors, and the BGE Compose mode downloads public weights and performs inference locally.

`DELETE /api/v1/candidates/me` removes the owned profile, its preferences, feedback, decisions and related audit records in one transaction. It keeps the shared job catalogue and separately stored synthetic evaluations. The local credential remains controlled by the operator. Existing backups remain subject to the operator's retention policy. Rotate or remove a demonstration credential through deployment configuration.

Keep hosted demo data synthetic. Establish backup encryption, retention, data export and provider governance before hosting real candidates. The repository includes a local deletion endpoint and a backup verification workflow. It has no scheduled archival process.
