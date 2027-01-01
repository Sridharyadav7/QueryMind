#!/bin/sh
# Runs once, when the gateway's own database is first created.
set -eu
psql -v ON_ERROR_STOP=1 -v app_password="$GATEWAY_DB_APP_PASSWORD" \
     --username "$POSTGRES_USER" --dbname "$POSTGRES_DB" <<'SQL'
CREATE ROLE gateway_app LOGIN PASSWORD :'app_password';
SQL
