\set ON_ERROR_STOP on

\getenv api_password API_DB_PASSWORD
\getenv notification_password NOTIFICATION_DB_PASSWORD
\getenv audit_password AUDIT_DB_PASSWORD
\getenv keycloak_password KEYCLOAK_DB_PASSWORD

BEGIN;

SELECT 'CREATE ROLE carebridge_user LOGIN'
WHERE NOT EXISTS (
    SELECT 1 FROM pg_roles WHERE rolname = 'carebridge_user'
)
\gexec

SELECT 'CREATE ROLE carebridge_notification_user LOGIN'
WHERE NOT EXISTS (
    SELECT 1 FROM pg_roles WHERE rolname = 'carebridge_notification_user'
)
\gexec

SELECT 'CREATE ROLE carebridge_audit_user LOGIN'
WHERE NOT EXISTS (
    SELECT 1 FROM pg_roles WHERE rolname = 'carebridge_audit_user'
)
\gexec

SELECT 'CREATE ROLE carebridge_keycloak_user LOGIN'
WHERE NOT EXISTS (
    SELECT 1 FROM pg_roles WHERE rolname = 'carebridge_keycloak_user'
)
\gexec

ALTER ROLE carebridge_user PASSWORD :'api_password';
ALTER ROLE carebridge_notification_user PASSWORD :'notification_password';
ALTER ROLE carebridge_audit_user PASSWORD :'audit_password';
ALTER ROLE carebridge_keycloak_user PASSWORD :'keycloak_password';

REVOKE ALL ON DATABASE carebridge_db FROM PUBLIC;
REVOKE ALL ON DATABASE carebridge_notification_db FROM PUBLIC;
REVOKE ALL ON DATABASE carebridge_audit_db FROM PUBLIC;
REVOKE ALL ON DATABASE keycloak_db FROM PUBLIC;

GRANT CONNECT ON DATABASE carebridge_db TO carebridge_user;
GRANT CONNECT ON DATABASE carebridge_notification_db TO carebridge_notification_user;
GRANT CONNECT ON DATABASE carebridge_audit_db TO carebridge_audit_user;
GRANT CONNECT ON DATABASE keycloak_db TO carebridge_keycloak_user;

COMMIT;

\connect carebridge_db

CREATE EXTENSION IF NOT EXISTS btree_gist;

REVOKE CREATE ON SCHEMA public FROM PUBLIC;
GRANT USAGE, CREATE ON SCHEMA public TO carebridge_user;

\connect carebridge_notification_db

REVOKE CREATE ON SCHEMA public FROM PUBLIC;
GRANT USAGE, CREATE ON SCHEMA public TO carebridge_notification_user;

\connect carebridge_audit_db

REVOKE CREATE ON SCHEMA public FROM PUBLIC;
GRANT USAGE, CREATE ON SCHEMA public TO carebridge_audit_user;

\connect keycloak_db

REVOKE CREATE ON SCHEMA public FROM PUBLIC;
GRANT USAGE, CREATE ON SCHEMA public TO carebridge_keycloak_user;
