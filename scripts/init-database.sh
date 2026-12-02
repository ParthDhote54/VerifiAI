#!/bin/bash
set -eu
psql --username "$POSTGRES_USER" --dbname "$POSTGRES_DB" --set=ON_ERROR_STOP=1 \
    --set=business_password="$VERIFIAI_BUSINESS_DB_PASSWORD" \
    --set=intelligence_password="$VERIFIAI_INTELLIGENCE_DB_PASSWORD" <<'SQL'
CREATE EXTENSION vector;
REVOKE CREATE ON SCHEMA public FROM PUBLIC;
CREATE ROLE business_service LOGIN PASSWORD :'business_password';
CREATE ROLE intelligence_service LOGIN PASSWORD :'intelligence_password';
CREATE SCHEMA business AUTHORIZATION business_service;
CREATE SCHEMA intelligence AUTHORIZATION intelligence_service;
REVOKE CONNECT ON DATABASE verifiai FROM PUBLIC;
GRANT CONNECT ON DATABASE verifiai TO business_service, intelligence_service;
SQL
