# Full Docker Environment

CareBridge provides a complete local multi-container environment
with four independent backend services, four PostgreSQL databases,
a Vue frontend with an Nginx gateway, RabbitMQ, Keycloak,
Prometheus and Grafana.

The backend consists of three Java 21 / Quarkus services and
one C# / ASP.NET Core .NET 10 integration service.

## Prerequisites

Java 21, Maven, Git, Docker Desktop, Docker Compose and PowerShell.

## Build and start

    powershell -NoProfile -ExecutionPolicy Bypass -File scripts/start-full.ps1

Restart using existing images:

    powershell -NoProfile -ExecutionPolicy Bypass -File scripts/start-full.ps1 -SkipBuild

The script generates local credentials on first installation,
builds the applications and waits for backend HTTP availability.

## Service addresses

| Service | Address |
|---|---|
| Frontend | http://localhost:5174 |
| API | http://localhost:8181 |
| Notification | http://localhost:8182 |
| Audit | http://localhost:8183 |
| Keycloak | http://localhost:8280 |
| RabbitMQ | http://localhost:15674 |
| Prometheus | http://localhost:9091 |
| Grafana | http://localhost:3002 |

## Authentication

The CareBridge realm and application clients are imported automatically.
Create a user in the carebridge realm, set a password and assign
the ADMIN, DOCTOR or NURSE realm role.

Non-administrative patient and appointment access requires
healthcare unit assignments.

## Credentials

Local credentials are stored in the ignored .env.full.local file.
Never commit or share this file. Preserve it when retaining database volumes.

## Stop the environment

    docker compose --env-file .env.full.local -p carebridge-full -f docker-compose.full.yml --profile monitoring stop

Stopping preserves database volumes.

## Verification

- 190 passing API regression tests
- Authenticated end-to-end integration tests
- RabbitMQ delivery to Notification and Audit
- HL7 FHIR R4 resource retrieval
- Healthcare unit creation through the frontend
- Appointment interval validation and overlap protection
- Prometheus monitoring of all four backend services
- Grafana dashboard verification
- Fresh installation with independent databases and credentials
- Manual browser authentication and role verification

## Limitations

This environment is intended for local development and demonstrations.
It uses synthetic healthcare data, HTTP and Keycloak development mode.

User provisioning is manual.
Startup checks verify HTTP availability, not comprehensive dependency health.
Local credentials are stored in plaintext.

Running multiple complete environments simultaneously may exceed
Docker Desktop memory limits. The fresh installation was verified
with the original environment stopped.

Production deployment, TLS and production-grade secret management
require additional configuration.

## C# integration extension

The full Docker environment includes the integration service
and its dedicated PostgreSQL database.

The startup script supports the FULL_INTEGRATION_DB_PASSWORD
credential and configures the Keycloak integration audience.

The integration API is available locally on port 8184 and
through the gateway at /api/integrations.

The full monitoring configuration includes the integration
metrics endpoint and a dedicated Grafana dashboard.

Existing database volumes are preserved during normal
application upgrades.

See [Integration Service](integration-service.md).
