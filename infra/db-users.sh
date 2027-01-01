#!/bin/sh
# Runs once, when one of our own databases is first created. It adds the limited user that the
# service signs in with; the owner only creates tables.
set -eu
psql -v ON_ERROR_STOP=1 -v app_user="$DB_APP_USER" -v app_password="$DB_APP_PASSWORD" \
     --username "$POSTGRES_USER" --dbname "$POSTGRES_DB" <<'SQL'
CREATE ROLE :"app_user" LOGIN PASSWORD :'app_password';
SQL
