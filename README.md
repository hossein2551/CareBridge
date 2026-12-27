# CareBridge

**A full-stack healthcare management and event-driven integration demo built with Java, Quarkus, C#, ASP.NET Core, PostgreSQL, RabbitMQ, Vue 3, TypeScript, and Keycloak.**

CareBridge is a portfolio project exploring how a healthcare administration platform can manage patients, healthcare units, and appointments through a secured REST API and a web interface. It demonstrates full-stack development, relational data modeling, authentication, role-based authorization, database migrations, and automated testing.

> **Demo project:** CareBridge uses fictional test data. It is not a certified medical system and must not be used to store real patient or medical information.

## Features

- **Patient management:** Create, view, update, search, filter, and paginate patient records. Authorized administrators can delete patients.
- **Healthcare units:** Manage healthcare unit information and associate patients with units.
- **Appointments:** Schedule visits, view bookings, and change scheduled appointments to `COMPLETED` or `CANCELLED`.
- **Appointment search:** Filter by patient name, healthcare unit, and status, with server-side pagination.
- **Dashboard:** View counts for patients, healthcare units, and appointments by status.

- **Security:** Authentication with Keycloak and role-based permissions for ADMIN, DOCTOR, and NURSE. Healthcare staff can only access patients and appointments belonging to their assigned healthcare units.
- **Testing:** Automated backend tests cover patient and appointment workflows, filtering, pagination, validation, and authorization.

- **Transactional Outbox:** Reliable event storage within the same database transaction as appointment creation.
- **Event-driven messaging:** RabbitMQ infrastructure with durable queues, topic-based routing, persistent messages, and publisher confirmations.
- **Connection resilience:** Automatic connection recovery, thread-safe connection management, and controlled shutdown during broker outages.
- **Integration testing:** Automated tests for message routing, authentication, connection recovery, and message persistence across broker restarts.
- **Automatic event publishing:** Scheduled publication of pending outbox events with configurable intervals and batch sizes.
- **Concurrent event processing:** PostgreSQL row-level locking with FOR UPDATE SKIP LOCKED.
- **Failure recovery:** Pending events remain in PostgreSQL during broker outages and are published automatically after recovery.
- **Retry mechanism:** Configurable exponential backoff and jitter reduce repeated publication attempts during temporary failures.
- **Persistent failure tracking:** Retry counters, retry timestamps, and error categories are stored in PostgreSQL.
- **Permanent failure isolation:** Unsupported events are marked as FAILED without blocking subsequent eligible events.
- **Independent Notification Service:** A separate Quarkus service consumes appointment events through RabbitMQ and uses its own PostgreSQL database.
- **Idempotent event processing:** Unique event identifiers and transactional persistence prevent duplicate notification records.
- **Consumer recovery:** Automatic recovery from temporary messaging and database processing failures using exponential backoff and jitter.
- **Reliable acknowledgement:** Messages are acknowledged only after successful transactional processing.

## Project Highlights

- Four independent backend services: three Java 21 / Quarkus services and one C# / ASP.NET Core .NET 10 integration service.
- Four service-owned PostgreSQL databases.
- Event-driven integration using RabbitMQ.
- Transactional Outbox and at-least-once delivery.
- Idempotent consumers and automated failure recovery.
- Keycloak authentication and role-based authorization.
- Vue 3 and TypeScript frontend.
- 1,162 passing automated backend tests: 1,023 Java and 139 C# tests, with zero failures, errors or skipped tests.
- Eight automated CI workflows and continuous delivery of five container images through GitHub Actions and GHCR.
- Centralized monitoring with Prometheus and Grafana.

CareBridge uses fictional healthcare data and is intended as a software engineering portfolio project.

## Verified Release Baseline

The following results were verified on December 27, 2026,
for commit `8cec9e4949fe647c5a93390186a1b796ed252b21`.

| Platform | Total | Passed | Failed | Errors | Skipped |
| --- | ---: | ---: | ---: | ---: | ---: |
| Java / Quarkus | 1023 | 1023 | 0 | 0 | 0 |
| C# / .NET 10 | 139 | 139 | 0 | 0 | 0 |
| **Total** | **1162** | **1162** | **0** | **0** | **0** |

- Eight successful CI workflows.
- Five versioned container images published to GHCR.
- Authenticated distributed Java-to-C# E2E verification.
- Successful authenticated direct and gateway E2E tests in CI.
- Zero HIGH or CRITICAL findings in the five container vulnerability reports.
- Six CycloneDX SBOM reports containing 1,548 component entries, including shared dependencies.

Verification evidence:

- [Java Backend CI](https://github.com/hossein2551/CareBridge/actions/runs/52169161069)
- [.NET Integration CI](https://github.com/hossein2551/CareBridge/actions/runs/52169161168)
- [Authenticated E2E CI](https://github.com/hossein2551/CareBridge/actions/runs/52169161056)
- [Continuous Delivery](https://github.com/hossein2551/CareBridge/actions/runs/52169161034)

These results describe a verified demonstration release.
They do not establish production readiness or regulatory compliance.

## C# Integration Service

The independent integration service uses ASP.NET Core .NET 10,
Clean Architecture, Entity Framework Core, PostgreSQL and RabbitMQ.

It consumes AppointmentCreated events published by the Java API,
validates the event contract and transforms the payload into a
simulated external integration format.

The service implements idempotent persistence, manual acknowledgements,
retry with exponential backoff and jitter, dead-letter routing,
Keycloak JWT authorization, OpenAPI, health checks, Prometheus
metrics and OpenTelemetry distributed tracing.

Its integration records are accessible through an ADMIN-only REST API.
No real external healthcare system receives these records.

See [Integration Service documentation](docs/integration-service.md).

## Tech stack

| Layer | Technology |
| --- | --- |
| Backend | Java 21, Quarkus, C#, ASP.NET Core .NET 10, REST APIs, Hibernate ORM with Panache, EF Core |
| Database | PostgreSQL, Flyway and EF Core migrations |
| Authentication and authorization | Keycloak, OpenID Connect, role-based access control |
| Frontend | Vue 3, TypeScript, Vite, Vue Router |
| Testing | JUnit 5, Mockito, REST Assured, Quarkus Test, Quarkus Test Security |
| Version control | Git and GitHub |
| Messaging | RabbitMQ 4.2.9, AMQP, RabbitMQ Java Client |
| Infrastructure | Docker, Docker Compose |
| Scheduling | Quarkus Scheduler |
| Monitoring | Micrometer, Prometheus, Grafana |
| CI/CD | GitHub Actions, Maven Surefire, Maven Failsafe, xUnit, GHCR |

## Repository structure

```text
CareBridge/
|-- carebridge-api/                   # Core REST API and outbox publisher
|-- carebridge-web/                   # Vue 3 frontend
|-- carebridge-notification-service/  # Independent notification consumer
|-- carebridge-audit-service/         # Independent audit consumer and REST API
|-- infrastructure/
|   |-- rabbitmq/
|   |-- prometheus/
|   |-- grafana/
|   `-- docker-compose.monitoring.yml
|-- .github/workflows/                # Automated CI pipelines
|-- docs/                             # Technical documentation and screenshots
|-- docker-compose.yml
|-- docker-compose.recovery-test.yml
|-- .env.example
`-- README.md
```

## Architecture

See the [detailed system architecture](docs/architecture.md) for design decisions, event flows, failure recovery and architectural trade-offs.

CareBridge is a distributed healthcare integration platform built around four independently running backend services. Each service owns its PostgreSQL database and communicates through well-defined interfaces.

```mermaid
flowchart TD
    USER[Healthcare Staff] --> WEB[Vue 3 / TypeScript]
    WEB -->|REST / JWT| API[CareBridge API :8080]
    WEB <-->|OIDC| KC[Keycloak :8180]
    KC -. Token validation .-> API
    API --> COREDB[(Core PostgreSQL)]
    COREDB --> OUTBOX[Transactional Outbox Publisher]
    OUTBOX --> RMQ[RabbitMQ Topic Exchange]
    RMQ --> NQ[Notification Queue]
    RMQ --> AQ[Audit Queue]
    NQ --> NOTIFY[Notification Service :8081]
    AQ --> AUDIT[Audit Service :8082]
    NOTIFY --> NDB[(Notification PostgreSQL)]
    AUDIT --> ADB[(Audit PostgreSQL)]
    ADMIN[Administrator] -->|Protected read-only REST| AUDIT
    KC -. Token validation .-> AUDIT
    PROM[Prometheus :9090] -. Metrics :9100 .-> API
    PROM -. Metrics :9101 .-> NOTIFY
    PROM -. Metrics :9102 .-> AUDIT
    GRAFANA[Grafana :3001] --> PROM
```

| Component | Responsibility |
| --- | --- |
| Core API | Patient management, healthcare units, appointments, access control and event publication |
| Notification Service | Asynchronous processing and persistence of simulated notifications |
| Audit Service | Independent audit event persistence and protected read-only access |
| RabbitMQ | Asynchronous event routing and durable messaging |
| Keycloak | Authentication and role-based authorization |
| PostgreSQL | Independent relational data storage for each backend service |
| Prometheus | Collection of application and infrastructure metrics |
| Grafana | Centralized visualization of service health and performance |

The architecture separates business operations, notification processing, audit persistence and external-format event transformation. Consumers do not directly access the core API database.

## Event-driven integration

CareBridge implements a distributed architecture with asynchronous communication and reliable event processing.

The current implementation includes:

- Transactional Outbox with PostgreSQL.
- Durable RabbitMQ exchanges and queues.
- Publisher confirms and mandatory publishing.
- Automatic connection recovery.
- Thread-safe connection management.
- Automated messaging and failure recovery tests.
- Isolated Docker-based integration test environments.

### Automatic outbox publishing

Appointment creation stores an event in PostgreSQL
within the same transaction as the appointment.

The Outbox Publisher automatically retrieves pending
events, locks them, and publishes them to RabbitMQ.

```text
Appointment REST API
        |
        v
Appointment + Outbox Event
(PostgreSQL transaction)
        |
        v
Outbox Publisher Scheduler
        |
        v
RabbitMQ Topic Exchange
        |
        +----> Notification Queue
        |             |
        |             v
        |      Notification Service (8081)
        |             |
        |             v
        |      Separate PostgreSQL Database
        |
        +----> Audit Queue
                      |
                      v
               Audit Service (8082)
```

Events are marked as PUBLISHED only after successful
RabbitMQ publisher confirmation.

Temporary publication failures preserve the event
in PostgreSQL and schedule another attempt using
exponential backoff and jitter.

Permanent event failures are marked as FAILED.
Interrupted or unexpected failures roll back the
database transaction.

The publisher uses:

- PostgreSQL FOR UPDATE SKIP LOCKED.
- A separate database transaction per event.
- Configurable publishing intervals and batch sizes.
- Automatic connection recovery.
- Persistent messages and publisher confirmations.
- Exponential backoff with configurable jitter.
- Persistent retry counters and failure information.
- Classification of transient and permanent failures.
- Preservation of event UUIDs across retries.

### Publisher configuration

| Environment variable | Default |
| --- | --- |
| OUTBOX_PUBLISHER_ENABLED | true |
| OUTBOX_PUBLISHER_INTERVAL | 5s |
| OUTBOX_PUBLISHER_BATCH_SIZE | 10 |
| OUTBOX_RETRY_INITIAL_DELAY_MS | 5000 |
| OUTBOX_RETRY_MAX_DELAY_MS | 300000 |
| OUTBOX_RETRY_MULTIPLIER | 2.0 |
| OUTBOX_RETRY_JITTER | 0.2 |

Temporary failures are retried without a fixed
attempt limit. The default retry delay starts at
5 seconds before jitter and increases exponentially
up to a maximum of 5 minutes.

Permanently failed events remain in PostgreSQL
for investigation and do not block normal pending
event selection.

### Observed integration test results

The following measurements were recorded during
local integration testing on December 17, 2026.

| Scenario | Observed result |
| --- | --- |
| Automatic publication of 7 events | 2.54 seconds |
| Automatic recovery of 5 events, standalone test | 35.31 seconds |
| Automatic recovery of 5 events, regression test | 26.90 seconds |
| Persistent messages across broker restart | Verified |
| Events retained during tested broker outages | 5 of 5 per run |
| Notification and audit queue delivery | 10 of 10 per recovery run |
| Failed publication attempts before recovery | 15 and 12 |
| Retry counters preserved after recovery | Verified |
| Observed event loss | 0 |
| Observed duplicate messages | 0 |

These measurements describe controlled local tests,
not production performance guarantees.

The implementation follows an at-least-once delivery
approach. Duplicate delivery remains possible if the
broker confirms publication but the database transaction
fails before committing.

### Independent Notification Service

The Notification Service consumes AppointmentCreated
events from RabbitMQ and persists simulated notification
records in its own PostgreSQL database.

The service demonstrates:

- Independent application lifecycle and database ownership.
- Validation of event metadata and JSON payloads.
- Idempotent persistence using unique event identifiers.
- Concurrent duplicate detection.
- Manual acknowledgement after successful database processing.
- Automatic consumer recovery using exponential backoff and jitter.
- Recovery after database commit but before broker acknowledgement.

The notification consumer does not directly access the
patient or appointment tables owned by the core API.

The implementation does not send real emails or SMS messages.

Consumer-side deduplication is implemented for the supported
notification event contract. Exactly-once message delivery
is not guaranteed.

### Independent Audit Service

The Audit Service consumes integration events from RabbitMQ and persists audit metadata in its own PostgreSQL database.

Implemented capabilities include:

- Independent database ownership and application lifecycle.
- Event metadata and payload validation.
- Immutable audit records through the application interface.
- Idempotent persistence and concurrent duplicate detection.
- Manual acknowledgement after successful transactional processing.
- Automatic consumer recovery with exponential backoff and jitter.
- Recovery after database commit but before broker acknowledgement.
- Read-only REST access with pagination and filtering.
- Keycloak authentication and ADMIN-only authorization.

The service records event identifiers, event types, aggregate metadata, routing keys, source services, healthcare unit identifiers and recording timestamps.

See the [Audit Service documentation](carebridge-audit-service/README.md) for configuration, testing and limitations.

Dead-letter queues and administrative replay remain outside the verified implementation.


See the [Notification Service documentation](carebridge-notification-service/README.md)
for configuration, event contracts, recovery tests, and limitations.

For architecture details, installation instructions,
integration tests, and current limitations, see the
[RabbitMQ integration documentation](docs/rabbitmq-integration.md).
## Role-based permissions

| Action | ADMIN | DOCTOR | NURSE |
| --- | :---: | :---: | :---: |
| View patients and appointments | Yes | Yes | Yes |
| Create or update patients | Yes | Yes | No |
| Delete patients | Yes | No | No |
| Create appointments | Yes | Yes | No |
| Complete or cancel appointments | Yes | Yes | No |

These are the permissions implemented in the patient and appointment APIs; this table is not a claim of production-grade security or compliance.

## Healthcare unit access control

CareBridge includes healthcare unit-based access control to prevent staff from accessing patient information outside their assigned units.

Each staff member can be assigned to one or more healthcare units in PostgreSQL. The backend uses the user's Keycloak identity to check these assignments.

### How it works

- ADMIN can access patients and appointments across all healthcare units.
- DOCTOR can view and manage patients and appointments within assigned healthcare units, according to their role permissions.
- NURSE can view patients and appointments within assigned healthcare units.
- Staff cannot access patients without an assigned healthcare unit.
- Unauthorized access returns HTTP 403 Forbidden.
- Patient and appointment searches are filtered in the database, including paginated results.

### Technical implementation

- Keycloak provides authentication and JWT access tokens.
- Quarkus validates authentication and enforces role-based authorization.
- PostgreSQL stores staff-to-healthcare-unit assignments.
- Flyway manages the database schema, including the staff assignment table.
- Backend services check permissions before accessing or modifying protected resources.

### Testing and troubleshooting

During development, I worked with:

- PostgreSQL queries to verify user assignments and patient relationships.
- HTTP status codes such as 200, 401, 403, 404, and 409.
- Quarkus application logs and error messages.
- JUnit and REST Assured tests.
- Keycloak authentication and JWT-based authorization.
- API testing to verify that staff cannot access another healthcare unit's data.

I also tested the authorization rules with a real Keycloak development account and confirmed that allowed requests succeed while unauthorized requests are rejected.

This is a demonstration of application security concepts, not a production-certified healthcare security solution.

## Getting started (local development)

### Prerequisites

- Java 21 and Maven
- Node.js and npm
- PostgreSQL
- Keycloak

- Docker Desktop and Docker Compose

### 1. Clone the project

```bash
git clone https://github.com/hossein2551/CareBridge.git
cd CareBridge
```

### 2. Configure PostgreSQL

Create the development and test databases expected by your local Quarkus configuration. Review `carebridge-api/src/main/resources/application.properties` for the configured database name, username, host, and test profile before running the application.

Do not commit database passwords. In PowerShell, you can set the password for the current terminal session without displaying it:

```powershell
$securePassword = Read-Host "PostgreSQL password" -AsSecureString
$env:QUARKUS_DATASOURCE_PASSWORD = (New-Object System.Net.NetworkCredential("", $securePassword)).Password
```

### 3. Configure Keycloak

Start Keycloak locally on `http://localhost:8180` and configure the development realm `carebridge` and the public client `carebridge-web` with PKCE. Set appropriate redirect URLs for `http://localhost:5173`, and configure the `ADMIN`, `DOCTOR`, and `NURSE` realm roles. Ensure your backend's OIDC configuration matches the Keycloak realm and client settings.

**Note:** These instructions describe manual local development. The full Docker environment also provides automated startup and Keycloak integration configuration.

### 4. Start the backend

For RabbitMQ setup and messaging integration tests,
follow the [RabbitMQ integration guide](docs/rabbitmq-integration.md).

Start RabbitMQ using the integration guide before
starting the backend with automatic event publishing enabled.

From a terminal with both PostgreSQL and RabbitMQ
password environment variables configured:

```powershell
cd carebridge-api
mvn quarkus:dev
```

The local API is expected at `http://localhost:8080`. Flyway applies pending database migrations during startup when configured accordingly.

### 5. Start the frontend

In a second terminal at the repository root:

```powershell
cd carebridge-web
npm install
npm run dev
```

Open `http://localhost:5173` and sign in with a development Keycloak account.

### 6. Start the Notification Service

The Notification Service requires its own PostgreSQL
development and test databases, database role, and
RabbitMQ credentials.

It runs on localhost:8081 by default.

Follow the [Notification Service setup instructions](carebridge-notification-service/README.md)
to configure and start the independent consumer.

The consumer is disabled by default and must be
explicitly enabled for local event processing.

### 7. Start the Audit Service

The Audit Service requires its own PostgreSQL development and test databases, RabbitMQ credentials and Keycloak configuration.

Follow the [Audit Service documentation](carebridge-audit-service/README.md).

The service runs on localhost:8082 by default.

### 8. Start monitoring

Follow the instructions in the Monitoring and Observability section to start Prometheus and Grafana.

## Example REST endpoints

| Method | Endpoint | Purpose |
| --- | --- | --- |
| GET | `/api/patients` | List patients |
| GET | `/api/patients/filter/page` | Search and filter patients with pagination |
| GET | `/api/healthcare-units` | List healthcare units |
| GET | `/api/appointments` | List appointments |
| GET | `/api/appointments/filter/page` | Search and filter appointments with pagination |
| GET | `/api/appointments/{id}` | Get an appointment |
| POST | `/api/appointments` | Schedule an appointment |
| PATCH | `/api/appointments/{id}/status` | Complete or cancel a scheduled appointment |

Example appointment filters:

```text
GET /api/appointments/filter/page?patientName=Sara&status=COMPLETED&page=0&size=10
```

Endpoints are protected according to the backend's authorization rules.

## Monitoring and Observability

The three Java services expose Micrometer metrics, while the C# integration service exposes prometheus-net metrics. Prometheus collects metrics from all four services, with provisioned Grafana dashboards.

| Component | Local URL |
| --- | --- |
| Core API metrics | http://localhost:9100/q/metrics |
| Notification Service metrics | http://localhost:9101/q/metrics |
| Audit Service metrics | http://localhost:9102/q/metrics |
| Prometheus | http://localhost:9090 |
| Grafana | http://localhost:3001 |

The Grafana dashboard contains eight monitoring panels:

- Service availability
- HTTP request rate
- Average HTTP response time
- HTTP 5xx error rate
- Process CPU usage
- JVM heap memory usage
- Active database connections
- Live JVM threads

Prometheus and Grafana run through Docker Compose with persistent storage, an automatically provisioned datasource and a version-controlled dashboard.

### Start monitoring

From the repository root:

```powershell
$password = Read-Host "Grafana admin password" -AsSecureString
$env:GRAFANA_ADMIN_PASSWORD = [System.Net.NetworkCredential]::new("", $password).Password

docker compose -p carebridge-monitoring -f infrastructure/docker-compose.monitoring.yml up -d
```

Start the three Java backend services and the C# integration service in development mode.

Open the dashboard at:

http://localhost:3001/d/carebridge-monitoring

All three Prometheus targets and all eight dashboard queries were verified during local development on December 23, 2026.

The management interfaces are intended for local development. Production exposure requires additional network restrictions and security configuration.

## Continuous Integration

GitHub Actions provides automated validation through separate backend and frontend workflows.

### Backend CI

The backend workflow validates all three Java services independently using:

- Java 21 and Maven.
- PostgreSQL 18 test databases.
- Docker-based RabbitMQ integration test infrastructure.
- Keycloak test infrastructure where required.
- Maven Surefire for regular tests.
- Maven Failsafe for integration tests.
- Application packaging.
- Uploaded test reports for troubleshooting.

### Frontend CI

The frontend workflow installs dependencies and validates the Vue 3 / TypeScript production build.

Both workflows successfully completed for commit `642f7a6` on December 23, 2026.

[View verified backend CI run](https://github.com/hossein2551/CareBridge/actions/runs/51386855314)

Continuous integration is implemented. Automated production deployment is not.


## Testing

Run the backend test suite from `carebridge-api` after configuring the test database and required environment variables:

```powershell
mvn test
```

### Historical regression test results

The following results were verified through GitHub Actions on December 23, 2026.

| Service | Regular tests | Integration tests | Total passed |
| --- | ---: | ---: | ---: |
| Core API | 150 | 26 | 176 |
| Notification Service | 168 | 27 | 195 |
| Audit Service | 226 | 26 | 252 |
| **Total** | **544** | **79** | **623** |

Failures: 0

Errors: 0

Skipped: 0

The automated test suites cover:

- REST API behavior and input validation.
- Patient and appointment management.
- Role-based authorization and healthcare unit access.
- Database constraints and transaction rollback.
- Concurrent event processing.
- Transactional outbox publishing.
- RabbitMQ routing and persistent messages.
- Retry policies and failure classification.
- Broker and database processing recovery.
- Idempotent consumer persistence.
- Recovery after database commit but before message acknowledgement.
- Audit record immutability, filtering and pagination.

Regular tests and dedicated integration tests use separate test configurations.

These results demonstrate the behavior covered by the automated tests, not a guarantee of production reliability or security.

[GitHub Actions test run](https://github.com/hossein2551/CareBridge/actions/runs/51386855314)

### Notification Service recovery tests

The following measurements were recorded during
controlled local integration testing on December 19, 2026.

| Scenario | Observed recovery time |
| --- | ---: |
| Controlled database write failure | 1.091 seconds |
| Broker outage with a pending message | 17.232 seconds |
| Broker outage while consumer was active | 14.589 seconds |
| Recovery using the actual Quarkus scheduler | 10.987 seconds |
| Broker failure after database commit and before ACK | 11.427 seconds |

The commit-before-ACK test observed two processing
attempts for one published event and exactly one
persisted notification record.

The database failure test simulated an INSERT failure,
not a complete PostgreSQL server outage.

Several tests invoked the scheduler maintenance method
directly. A separate test verified recovery using the
actual Quarkus scheduler.

These are individual local test observations,
not production performance benchmarks.

### Frontend build

Run the frontend production build from `carebridge-web`:

```powershell
npm run build
```

The backend tests use a separate PostgreSQL test database (`carebridge_test_db`). Do not point the test configuration at a database containing real or valuable data.

## Current scope and limitations

CareBridge is intended as a learning and portfolio project. It does not provide electronic health record functionality, clinical decision support, a complete regulatory audit trail, production deployment automation, or a completed privacy/compliance assessment. Appointment status and date/time handling are simplified compared with a production scheduling system. Real-world deployments would require additional work on security, privacy, auditability, accessibility, resilience, and operations.

The messaging implementation has been verified using
synthetic events and controlled failure scenarios.

Idempotent notification and audit persistence is implemented,
but exactly-once message delivery is not guaranteed.

The following limitations remain:

- Notifications are simulated database records.
- Dead-letter queues and administrative replay are not implemented.
- Permanent consumer failures currently pause consumption.
- Consumer retry scheduling state is maintained in memory.
- A complete authenticated REST-to-consumer end-to-end test
  has not yet been completed.
- Local messaging uses shared broker credentials without TLS.
- Local monitoring is implemented, but production monitoring hardening and deployment automation are not complete.
- Development and test databases use the same role within
  each service, although the databases themselves are separate.
- Recovery tests do not establish the absence of resource
  leaks under every possible failure condition.

See the [Notification Service documentation](carebridge-notification-service/README.md)
for additional implementation-specific limitations.

Automated messaging and authorization tests do not constitute a complete authenticated end-to-end verification across all services.

The recovery measurements represent controlled local
test scenarios, not production availability or
performance guarantees.

## Project goals

CareBridge was developed to practice end-to-end software engineering: designing domain models and APIs, persisting relational data, securing backend operations, building usable frontend workflows, and validating behavior with automated tests.

---

## Application Screenshots

The following screenshots demonstrate the CareBridge user interface and its main features. All patient data shown is fictional and used for demonstration purposes.

### Dashboard

Overview of registered patients, healthcare units, appointments, and appointment statuses.

![CareBridge Dashboard](docs/screenshots/dashboard.png)

### Patient Management

Patient registry with search, healthcare unit filtering, pagination, and patient management.

![CareBridge Patient Management](docs/screenshots/patients.png)

### Appointment Management

Appointment booking and management with patient search, filtering, pagination, and status tracking.

![CareBridge Appointments](docs/screenshots/appointments.png)

### Healthcare Units

Healthcare unit directory with search and patient relationships.

![CareBridge Healthcare Units](docs/screenshots/healthcare-units.png)

## Monitoring Dashboard

![CareBridge Grafana Dashboard](docs/screenshots/monitoring.png)

The original Grafana dashboard provides monitoring of the three Java services. A separate dashboard monitors the C# integration service.

The screenshot shows all services running during controlled local demonstration traffic, including HTTP request rates, response times, server errors, CPU usage, JVM memory, database connections and JVM threads.

These observations demonstrate local monitoring capabilities, not production performance benchmarks.

## Dead-letter queues and administrative replay

Permanent message-processing failures are rejected without requeueing.
RabbitMQ routes rejected messages to service-specific dead-letter queues:

- `carebridge.notification.dlq`
- `carebridge.audit.dlq`

Consumers remain operational after rejecting permanently invalid messages.
Transient failures continue to use the existing retry mechanism.

Administrative replay endpoints:

- `POST /api/admin/dead-letters/notification/replay`
- `POST /api/admin/dead-letters/audit/replay`

Both endpoints require the ADMIN role and replay one message per request.

Replay preserves the message ID, payload and original routing key.
Service-specific replay exchanges prevent unintended delivery to other services.

The dead-letter message is acknowledged only after successful publisher
confirmation and routing.

HTTP responses:

- 200: Message replayed.
- 204: Dead-letter queue is empty.
- 400: Unsupported service.
- 401: Authentication required.
- 403: Insufficient permissions.
- 503: Replay unavailable.

Verification includes RabbitMQ integration tests, consumer regression tests,
simulated publishing failures and HTTP authorization tests.

Limitations: Classic RabbitMQ queues do not guarantee lossless dead-letter
transfer under every broker failure. Replay follows at-least-once delivery
semantics and may produce duplicates during interrupted acknowledgements.
Replaying an unchanged invalid message may return it to the dead-letter queue.
HTTP authorization tests use simulated identities rather than live Keycloak tokens.

## HL7 FHIR R4 Integration

CareBridge exposes authenticated, read-only FHIR R4
Patient, Organization and Appointment resources.

The integration includes:

- Typed HAPI FHIR 9.0.1 resource models.
- Database-backed search and paginated searchset Bundles.
- Three experimental FHIR R4 resource profiles.
- Resource validation and typed OperationOutcome responses.
- Healthcare unit authorization and privacy controls.
- UTC conversion and database-level appointment overlap protection.
- Distributed Java-to-C# FHIR Appointment transformation.
- Shared cross-language contracts and authenticated E2E verification.

CareBridge implements a restricted read-only FHIR interface,
not a complete or certified FHIR server.

See [FHIR integration documentation](docs/fhir-integration.md)
for supported endpoints, security, verification and limitations.

## Complete Docker Environment

CareBridge supports a complete multi-container environment
with a single PowerShell startup command.

See the [Full Docker Environment guide](docs/docker-environment.md)
for installation, authentication, monitoring and verification.


## Continuous Delivery

See [Continuous Delivery](docs/continuous-delivery.md) for automated container publication and release verification.

## Security Architecture

See [Security Architecture](docs/security.md) for authentication, authorization, JWT audience validation and automated security verification.


## Event Contracts and Versioning

See [Event Contracts and Versioning](docs/event-contracts.md) for versioned messaging, compatibility rules and JSON Schema contracts.

## API Documentation

See [OpenAPI and Swagger UI](docs/openapi.md).


## API Gateway

NGINX provides same-origin API routing, rate limiting, security headers and request correlation.

[API Gateway documentation](docs/api-gateway.md)


## Resilience and Fault Tolerance

See [Resilience and Fault Tolerance](docs/resilience.md) for circuit breaker, bulkhead, timeout handling and fault injection tests.

## Distributed Tracing and Structured Logging

CareBridge uses OpenTelemetry, Jaeger, W3C Trace Context
and structured JSON logging to observe asynchronous event
processing across all four backend services.

Trace context is preserved across transactional outbox processing,
RabbitMQ outages and publishing retries.

See [Distributed Tracing and Structured Logging](docs/distributed-tracing.md).


## DevSecOps

CareBridge integrates CodeQL, Gitleaks, Trivy, Dependabot configuration
and CycloneDX SBOM generation into its security and delivery workflow.

Verified container scans reduced HIGH vulnerability findings from
19 to 0, with no CRITICAL findings and no vulnerability exceptions.

See [DevSecOps documentation](docs/devsecops.md) for implementation,
verification results and limitations.

## Kubernetes Deployment

CareBridge supports local Kubernetes deployment with:

- Independent backend deployments and persistent infrastructure.
- ConfigMaps, Secrets and health probes.
- Horizontal API scaling.
- Rolling updates and deployment rollback.
- Verified database, message and identity persistence.
- Authenticated end-to-end testing.
- Transactional Outbox recovery during RabbitMQ outages.
- Kubernetes manifest generation and script validation in CI.

Continuous Delivery requires successful Kubernetes CI before publishing container images.

See [Kubernetes Deployment](docs/kubernetes-deployment.md) for installation, recovery measurements, verification results and current limitations.
