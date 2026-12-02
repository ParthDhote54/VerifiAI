# ADR 0001 · Two services with distinct data ownership

Java owns transactions, access control, effective preferences and final job decisions. Python owns structured extraction and AI-related data processing. Two schemas on one PostgreSQL instance give role-level isolation with one local database to operate. Synchronous REST exposes typed boundaries and permits each service to fail independently. PostgreSQL full-text and exact pgvector retrieval cover the initial catalogue without additional search infrastructure.
