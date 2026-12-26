#!/bin/sh

set -eu

: "${PGHOST:?PostgreSQL host required}"
: "${PGUSER:?PostgreSQL administrator required}"
: "${PGPASSWORD:?PostgreSQL administrator password required}"
: "${API_DB_PASSWORD:?API database password required}"
: "${NOTIFICATION_DB_PASSWORD:?Notification database password required}"
: "${AUDIT_DB_PASSWORD:?Audit database password required}"
: "${KEYCLOAK_DB_PASSWORD:?Keycloak database password required}"

export PGPORT=5432
export PGDATABASE=postgres
export PGSSLMODE=verify-full
export PGSSLROOTCERT=/etc/ssl/certs/ca-certificates.crt
export PGCONNECT_TIMEOUT=10

psql -X -v ON_ERROR_STOP=1 \
    -f /opt/carebridge/bootstrap.sql

echo "CareBridge database initialization completed."
