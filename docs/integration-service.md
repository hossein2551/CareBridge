# CareBridge Integration Service

## 1. Overview

The Integration Service is an independent C# and ASP.NET Core
.NET 10 microservice within the CareBridge distributed platform.

It demonstrates interoperability between Java and .NET services
through asynchronous messaging, independent persistence and
versioned event contracts.

The service consumes appointment events and transforms them
into a simulated external integration format.

It does not transmit information to real healthcare systems.

## 2. Technology stack

| Area | Technology |
| --- | --- |
| Language | C# |
| Runtime | .NET 10 |
| Web framework | ASP.NET Core |
| Architecture | Clean Architecture |
| Persistence | Entity Framework Core |
| Database | PostgreSQL |
| Messaging | RabbitMQ |
| Authentication | Keycloak and JWT Bearer |
| API documentation | OpenAPI |
| Monitoring | prometheus-net, Prometheus, Grafana |
| Tracing | OpenTelemetry, Jaeger |
| Testing | xUnit, WebApplicationFactory |
| Deployment | Docker Compose, Kubernetes |
| CI/CD | GitHub Actions, GHCR |

## 3. Application architecture

The solution separates responsibilities into four projects.

| Project | Responsibility |
| --- | --- |
| Domain | Entities, state transitions and domain rules |
| Application | Processing contracts, transformation and interfaces |
| Infrastructure | PostgreSQL persistence and RabbitMQ event parsing |
| API | REST controllers, authentication, consumer hosting and observability |

The Domain project does not depend on infrastructure.
Application interfaces separate business processing from
database implementation.

The API project acts as the composition root and configures
dependency injection.

## 4. Distributed event flow

```mermaid
flowchart TD
    API[Java Core API] --> OUTBOX[Transactional Outbox]
    OUTBOX --> MQ[RabbitMQ]
    MQ --> NS[Notification Service]
    MQ --> AS[Audit Service]
    MQ --> IS[C# Integration Service]
    IS --> VAL[Event validation]
    VAL --> TRANS[Event transformation]
    TRANS --> DB[(Integration PostgreSQL)]
    DB --> ACK[Manual acknowledgement]
    VAL -->|Invalid event| DLQ[Integration DLQ]
```

The service receives AppointmentCreated events through RabbitMQ.

Processing consists of:

1. Validate message metadata and the event contract.
2. Check whether the event UUID has already been processed.
3. Transform the original appointment payload.
4. Persist the integration record transactionally.
5. Acknowledge the RabbitMQ delivery after successful persistence.

Duplicate deliveries are acknowledged without creating
additional integration records.

## 5. Event contract

The supported event type is AppointmentCreated.

| Field | Requirement |
| --- | --- |
| Message ID | Non-empty UUID |
| Event type | AppointmentCreated |
| Routing key | appointment.created |
| Content type | application/json |
| Content encoding | UTF-8 |
| Event version | Version 1 or supported legacy message |
| Appointment ID | Positive integer |
| Healthcare unit ID | Positive integer |
| Appointment time | Valid local date and time |
| Status | SCHEDULED |

Unsupported versions, malformed JSON, duplicate JSON properties
and invalid required fields are rejected.

Unknown payload fields are tolerated for compatible extensions.

The transformation supports two compatible representations.

Legacy events produce the original simulated external
appointment envelope containing the event UUID, schema
version, source system, external references, scheduled time
and booked status.

The legacy envelope is not an HL7 FHIR resource.

Extended version 1 events contain three additional fields:

- patientId
- appointmentStartUtc
- appointmentEndUtc

All three fields must be present together or absent together.
The parser validates identifiers, UTC timestamps and
chronological ordering.

Extended events produce a FHIR R4 Appointment resource with
the local CareBridge profile, patient and organization
references, UTC start and end times, and booked status.

The shared Java and C# transformation fixture is located at
contracts/fhir/appointment-transformation-v1.json.

This is an appointment-creation transformation, not a
complete bidirectional FHIR synchronization service.

See [FHIR integration](fhir-integration.md).

## 6. Database and idempotency

The service owns the carebridge_integration_db database.

Entity Framework Core manages schema migrations.

The integration_events table stores:

- Internal record ID.
- Original event UUID.
- Event type and source service.
- Original JSON payload.
- Transformed JSON payload.
- Processing status.
- Received and processed timestamps.
- Optional error information.

A unique database index on EventId prevents duplicate records,
including concurrent processing attempts.

The database model supports Pending, Processed and Failed
states. The current successful processing flow persists
Processed records.

Transient processing failures are retried rather than
automatically persisted as Failed records.

## 7. Messaging and failure recovery

| Component | Name |
| --- | --- |
| Source exchange | carebridge.events |
| Routing key | appointment.created |
| Main queue | carebridge.integration |
| Dead-letter exchange | carebridge.dead-letter |
| Dead-letter queue | carebridge.integration.dlq |
| Replay exchange | carebridge.replay.integration |

The consumer uses manual acknowledgements and configurable
prefetch.

Temporary processing failures interrupt consumption.
Unacknowledged messages become eligible for redelivery.

Reconnection uses exponential backoff and jitter.

Invalid messages are rejected without requeueing and routed
to the service-specific dead-letter queue.

The database commit and acknowledgement recovery test verifies
that an interrupted acknowledgement does not produce a
duplicate database record.

Delivery semantics remain at-least-once.

## 8. REST API

All integration record endpoints require the ADMIN realm role.

| Method | Endpoint | Purpose |
| --- | --- | --- |
| GET | /api/integrations | Paginated integration records |
| GET | /api/integrations/{eventId} | Find record by event UUID |
| GET | /api/integrations/summary | Processing status totals |

The list endpoint supports offset, limit and status filtering.

The default offset is 0 and the default limit is 20.
The maximum limit is 100.

Invalid query parameters return HTTP 400.
Unknown event identifiers return HTTP 404.

Responses expose processing metadata rather than original
or transformed payloads.

## 9. Authentication and authorization

Keycloak issues JWT access tokens.

The service validates:

- Token issuer.
- Intended audience: carebridge-integration-service.
- Cryptographic signature.
- Token expiration and lifetime.
- ADMIN membership in realm_access.roles.

Anonymous or invalid authentication returns HTTP 401.
Authenticated users without the required role receive HTTP 403.

HTTPS metadata is required outside Development and Testing.

Local Docker and Kubernetes environments use explicitly
configured development settings.

OpenAPI documentation is available in Development.
Production does not expose the OpenAPI endpoint.

## 10. Health and observability

| Endpoint | Responsibility |
| --- | --- |
| /health/live | Application liveness |
| /health/ready | PostgreSQL and consumer readiness |
| /metrics | Prometheus metrics |

When enabled, RabbitMQ consumer connectivity contributes
to readiness.

A broker interruption can make the service unready without
making the application itself unavailable at the liveness endpoint.

The full Docker environment exposes metrics internally on
management port 9103.

The API gateway does not expose management endpoints.

Custom metrics cover processed events, duplicates, rejected
events, processing failures, connection failures, consumer
connectivity and processing duration.

These counters describe processing observations and attempts,
not guaranteed broker delivery totals.

A dedicated Grafana dashboard provides integration service
monitoring.

OpenTelemetry propagates W3C trace context from Java publishing
operations to C# consumer spans.

Structured JSON logs include trace and span identifiers.

Cross-language tracing was verified during normal processing
and controlled RabbitMQ interruption and recovery.

## 11. Configuration

Configuration is supplied through environment variables.

| Variable | Purpose |
| --- | --- |
| ConnectionStrings__IntegrationDb | PostgreSQL connection |
| Database__ApplyMigrations | Apply EF Core migrations at startup |
| RabbitMq__Host | Broker hostname |
| RabbitMq__Port | Broker port |
| RabbitMq__Username | Broker username |
| RabbitMq__Password | Broker password |
| RabbitMq__Queue | Consumer queue |
| RabbitMq__ConsumerEnabled | Enable event consumption |
| RabbitMq__PrefetchCount | Maximum unacknowledged deliveries |
| RabbitMq__RetryInitialDelayMs | Initial retry delay |
| RabbitMq__RetryMaxDelayMs | Maximum retry delay |
| RabbitMq__RetryMultiplier | Exponential retry multiplier |
| RabbitMq__RetryJitter | Retry jitter |
| Keycloak__Authority | Expected token issuer |
| Keycloak__MetadataAddress | OIDC discovery endpoint override |
| Keycloak__Audience | Required token audience |
| Keycloak__RequireHttpsMetadata | HTTPS metadata requirement |
| Metrics__ManagementPort | Dedicated metrics port |
| Tracing__Enabled | Enable OpenTelemetry tracing |
| OTEL_EXPORTER_OTLP_ENDPOINT | OTLP collector endpoint |

Credentials must not be committed to the repository.

## 12. Local Docker deployment

From the repository root, use PowerShell:

```powershell
.\scripts\start-full.ps1
```

The full environment includes the integration application,
its PostgreSQL database, RabbitMQ, Keycloak, Java services
and the frontend.

| Component | Local address |
| --- | --- |
| Integration API | http://localhost:8184 |
| API gateway | http://localhost:5174 |
| Keycloak | http://localhost:8280 |

Authenticated distributed verification:

```powershell
.\scripts\setup-e2e-auth.ps1
.\scripts\run-e2e.ps1 -Integration
.\scripts\run-e2e.ps1 -Gateway -Integration
```

See the Docker environment guide for credentials and startup
configuration.

## 13. Kubernetes deployment

The integration service has an independent Deployment,
Service, ConfigMap and PostgreSQL StatefulSet.

Database credentials are supplied through Kubernetes Secrets.

The implementation includes resource limits, non-root
execution, startup probes, readiness probes, liveness probes
and persistent database storage.

Local Kubernetes verification covered:

- Authenticated distributed event delivery.
- Integration application replacement.
- Database pod replacement and data persistence.
- RabbitMQ interruption and consumer recovery.
- Transactional outbox recovery across Java and C# consumers.

The verified integration deployment used a locally available
container image. A fresh cluster installation using only
published images has not yet been verified.

## 14. Automated testing

The test suite includes:

- Domain state transitions.
- Event parsing and validation.
- Event transformation.
- Idempotent processing.
- Concurrent duplicate processing.
- Database uniqueness constraints.
- Commit-before-acknowledgement recovery.
- REST endpoint behavior.
- JWT authentication and authorization.
- OpenAPI configuration.
- Health checks.
- Prometheus metrics.
- Trace context extraction.
- Structured log correlation.

The integration test suite uses a separate PostgreSQL test
database, RabbitMQ and Keycloak.

Run the suite from carebridge-integration-service after
configuring the required test environment:

```powershell
.\run-tests.ps1
```

Do not use a production or valuable development database
as the test database.

## 15. CI/CD and verified release

Verified on December 27, 2026.

Release commit: cfee7cb3fc04f524fbb8af5b614397a63423896b.

| Verification | Result |
| --- | --- |
| C# automated tests | 114/114 passed |
| Java automated tests | 871/871 passed |
| Combined backend tests | 985/985 passed |
| Failed tests | 0 |
| Skipped tests | 0 |
| CI workflows | 8/8 passed |
| Published container images | 5 |
| Integration image HIGH findings | 0 |
| Integration image CRITICAL findings | 0 |
| Integration image SBOM entries | 131 |
| Direct release E2E | Passed |
| Gateway release E2E | Passed |

The integration CI workflow restores dependencies, checks
NuGet vulnerabilities, prepares infrastructure, applies
database migrations, runs tests and builds the container.

Continuous Delivery publishes a versioned GHCR image after
CI and security validation.

The verified image is:

ghcr.io/hossein2551/carebridge-integration-service:sha-cfee7cb3fc04f524fbb8af5b614397a63423896b

Verification evidence:

- [Integration CI](https://github.com/hossein2551/CareBridge/actions/runs/52100751402)
- [Backend CI](https://github.com/hossein2551/CareBridge/actions/runs/52100751347)
- [Authenticated E2E](https://github.com/hossein2551/CareBridge/actions/runs/52100751494)
- [Continuous Delivery](https://github.com/hossein2551/CareBridge/actions/runs/52100751491)

The C# test count was verified from the CI log.
The original TRX upload path was incorrect and has been
corrected, pending verification in the next CI run.

## 16. Limitations

- Synthetic healthcare data only.
- No real external healthcare system integration.
- No exactly-once broker delivery guarantee.
- Integration DLQ replay is available through RabbitMQ,
  but not through the existing administrative replay REST API.
- Classic dead-letter queues do not guarantee lossless
  transfer under every broker failure.
- Local development authentication and monitoring settings
  require additional production hardening.
- Kubernetes network isolation has not been verified.
- No verified live Azure deployment of this service.
- No healthcare regulatory compliance certification.
- Controlled failure tests do not establish production
  availability guarantees.

## 17. Related documentation

- [System architecture](architecture.md)
- [RabbitMQ integration](rabbitmq-integration.md)
- [Event contracts](event-contracts.md)
- [Security](security.md)
- [Docker environment](docker-environment.md)
- [Kubernetes deployment](kubernetes-deployment.md)
- [Distributed tracing](distributed-tracing.md)
- [Testing strategy](testing-strategy.md)
- [Continuous Delivery](continuous-delivery.md)
- [DevSecOps](devsecops.md)


## Advanced FHIR verification baseline

| Verification | Result |
| --- | --- |
| C# automated tests | 139/139 passed |
| Java automated tests | 1023/1023 passed |
| Combined backend tests | 1162/1162 passed |
| C# FHIR-specific test cases | 25 |
| Failures, errors and skipped tests | 0 |
| CI/CD workflows | 9/9 passed |
| Published application images | 5 |
| Integration image HIGH findings | 0 |
| Integration image CRITICAL findings | 0 |
| Integration image SBOM entries | 131 |

The C# test count was verified directly from the downloaded
TRX artifact of Integration CI run 52169161168.

The distributed E2E workflow verifies relevant FHIR fields
against the Java API representation.

The earlier release results remain historical evidence.
