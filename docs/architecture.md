# CareBridge 2.0 - System Architecture

## 1. Architecture Overview

CareBridge is a distributed healthcare integration platform designed to demonstrate independent services, asynchronous communication, reliable event processing, application security and observability.

```mermaid
flowchart TD
    USER[Healthcare Staff] --> WEB[Vue 3 Frontend]
    WEB <-->|OIDC| KC[Keycloak]
    WEB -->|REST / JWT| GW[Nginx API Gateway]
    GW -->|REST / FHIR R4| API[Java Core API]
    GW -->|Protected REST| AS[Java Audit Service]
    GW -->|Protected REST| IS[C# Integration Service]
    API --> DB1[(Core PostgreSQL)]
    DB1 --> OUTBOX[Transactional Outbox Publisher]
    OUTBOX --> RMQ[RabbitMQ - carebridge.events]
    RMQ -->|appointment.created| NQ[carebridge.notification]
    RMQ -->|appointment.#| AQ[carebridge.audit]
    RMQ -->|appointment.created| IQ[carebridge.integration]
    NQ --> NS[Java Notification Service]
    AQ --> AS
    IQ --> IS
    NS --> DB2[(Notification PostgreSQL)]
    AS --> DB3[(Audit PostgreSQL)]
    IS --> DB4[(Integration PostgreSQL)]
    KC -. JWT validation .-> API
    KC -. JWT validation .-> AS
    KC -. JWT validation .-> IS
```

## 2. Service Boundaries

| Service | Responsibility | Database |
| --- | --- | --- |
| Core API | Patients, healthcare units, appointments and event publication | carebridge_db |
| Notification Service | Simulated notification processing | carebridge_notification_db |
| Audit Service | Audit event persistence and protected read-only access | carebridge_audit_db |
| Integration Service | Event validation and FHIR R4 Appointment transformation | carebridge_integration_db |

Each backend service has its own application lifecycle, database configuration and automated test suite.

Consumers do not directly access the Core API database.

## 3. Event Processing

```mermaid
sequenceDiagram
    participant Client
    participant API as Core API
    participant DB as Core PostgreSQL
    participant Publisher as Outbox Publisher
    participant MQ as RabbitMQ
    participant NS as Notification Service
    participant AS as Audit Service

    Client->>API: Create appointment
    API->>DB: Save appointment and outbox event
    DB-->>API: Transaction committed
    API-->>Client: HTTP response
    Publisher->>DB: Retrieve pending event
    Publisher->>MQ: Publish persistent event
    MQ-->>Publisher: Publisher confirmation
    Publisher->>DB: Mark event as published

    par Notification processing
        MQ->>NS: Deliver event
        NS->>NS: Validate and persist transactionally
        NS-->>MQ: Acknowledge after commit
    and Audit processing
        MQ->>AS: Deliver event
        AS->>AS: Validate and persist transactionally
        AS-->>MQ: Acknowledge after commit
    end
```

### Cross-language event processing

```mermaid
sequenceDiagram
    participant API as Java API
    participant MQ as RabbitMQ
    participant IS as C# Integration Service
    participant DB as Integration PostgreSQL

    API->>MQ: AppointmentCreated
    MQ->>IS: Deliver event with UUID
    IS->>IS: Validate and transform
    IS->>DB: Persist with unique event ID
    DB-->>IS: Commit successful
    IS-->>MQ: Manual acknowledgement
```

The integration service uses ASP.NET Core .NET 10,
Clean Architecture and Entity Framework Core.

It preserves the original event UUID. Duplicate deliveries
do not create additional integration records.

Temporary processing failures trigger reconnection with
exponential backoff and jitter. Invalid messages are rejected
and routed to the integration dead-letter queue.

## 4. Architectural Decisions

### Database per Service

Each service owns its database.

Benefits:

- Reduced coupling between services.
- Independent schema migrations.
- Clear data ownership.
- Independent persistence testing.

Trade-offs:

- Increased infrastructure complexity.
- No shared transaction across all services.
- Eventual consistency between service-owned data.

### Transactional Outbox

Appointment data and its corresponding outbox event are stored within the same database transaction.

This avoids the inconsistency that could occur if the appointment were committed but event publication failed immediately afterwards.

The publisher processes pending events asynchronously.

### At-Least-Once Delivery

RabbitMQ publisher confirmations and manual consumer acknowledgements support reliable message processing.

Duplicate delivery remains possible, particularly when a failure occurs between database commit and message acknowledgement.

Consumers therefore use unique event identifiers and idempotent persistence.

Exactly-once message delivery is not guaranteed.

### Asynchronous Communication

RabbitMQ separates appointment creation from notification, audit and external-format integration processing.

A temporary consumer outage does not require the Core API to synchronously wait for the unavailable consumer.

This introduces eventual consistency and additional operational complexity.

## 5. Failure Recovery

| Failure scenario | Implemented recovery mechanism |
| --- | --- |
| Temporary publisher failure | Persistent outbox retry |
| RabbitMQ interruption | Connection and consumer recovery |
| Temporary consumer database processing failure | Transaction rollback and retry |
| Duplicate event delivery | Idempotent persistence |
| Failure after consumer commit but before ACK | Redelivery and duplicate detection |
| Concurrent outbox processing | PostgreSQL row locking |
| Permanent publisher failure | Failed event state and failure information |

Retry policies use exponential backoff and configurable jitter.

These mechanisms have been validated through controlled automated tests.

## 6. Security Architecture

Keycloak provides authentication and JWT access tokens.

The Core API enforces role-based authorization and healthcare unit access restrictions.

The Audit REST API requires the ADMIN realm role and the configured token audience.

Authorization is enforced by backend services rather than relying exclusively on frontend restrictions.

Credentials are supplied through environment variables.

The Integration Service validates JWT issuer, audience,
signature and expiration. Its read-only REST endpoints
require the IntegrationAdmin authorization policy.

### Container Security

All five application containers have been verified in Kubernetes
with the following runtime security controls:

- Non-root execution.
- All Linux capabilities dropped.
- Privilege escalation disabled.
- RuntimeDefault seccomp profile.

The Java services run with UID 185, the C# service with
UID 1654 and the Nginx gateway with UID 101.

The Java services retain GID 0. Read-only root filesystems
are not enforced.

These controls apply to application containers, not all
infrastructure containers.

Kubernetes NetworkPolicies are prepared and syntax-validated,
but effective network isolation has not been verified.

See [Security](security.md) for detailed verification results.

## 7. Observability

```mermaid
flowchart LR
    API[Core API :9100] -->|Metrics| PROM[Prometheus :9090]
    NS[Notification Service :9101] -->|Metrics| PROM
    AS[Audit Service :9102] -->|Metrics| PROM
    IS[C# Integration Service :9103] -->|Metrics| PROM
    GRAFANA[Grafana :3001] -->|PromQL queries| PROM
```

Prometheus scrapes Micrometer metrics from the three Java services and prometheus-net metrics from the C# integration service.

Grafana provides a shared dashboard for availability, HTTP traffic, response times, server errors, CPU, JVM memory, database connections and JVM threads.

The monitoring configuration is version-controlled and provisioned through Docker Compose.

The C# service exposes Prometheus metrics on management
port 9103 in the full Docker environment and has a dedicated
Grafana dashboard.

OpenTelemetry and W3C Trace Context connect Java publishing
spans with C# consumer spans. Structured logs contain
trace correlation identifiers.

## 8. Automated Quality Assurance

Historical GitHub Actions results from December 23, 2026:

| Service | Regular tests | Integration tests |
| --- | ---: | ---: |
| Core API | 150 | 26 |
| Notification Service | 168 | 27 |
| Audit Service | 226 | 26 |
| Total | 544 | 79 |

All 623 backend tests passed without failures, errors or skipped tests.

The frontend production build also passed.

Backend CI run:
https://github.com/hossein2551/CareBridge/actions/runs/51386855314

### Historical cross-language baseline

On December 27, 2026, commit
`cfee7cb3fc04f524fbb8af5b614397a63423896b`
passed 871 Java tests and 114 C# tests.

All 985 backend tests passed without failures, errors
or skipped tests.

All eight CI workflows and Continuous Delivery passed.
Five container images were published to GHCR and verified
through authenticated distributed E2E tests.

### Advanced FHIR verified baseline

The phase 26 implementation passed 1023 Java tests and
139 C# tests, for a combined total of 1162 backend tests.

No failures, errors or skipped tests were reported.

All eight CI workflows and Continuous Delivery passed.
Five application images were published to GHCR.

The Java API now provides typed FHIR R4 resources,
database-backed search, paginated Bundles, experimental
profiles and resource validation.

Extended AppointmentCreated events support FHIR Appointment
transformation in the independent C# integration service.

See [FHIR integration](fhir-integration.md) for the
supported contract, security controls and limitations.

## 9. Current Limitations

- Synthetic healthcare data only.
- Simulated notifications rather than real email or SMS delivery.
- No guarantee of exactly-once message delivery.
- Service-specific dead-letter queues are implemented. Administrative replay supports notification and audit queues; integration replay is available through the broker.
- Authenticated cross-service E2E tests are implemented, but do not cover every possible production failure scenario.
- Local development monitoring rather than hardened production monitoring.
- No automated production deployment.
- No completed healthcare regulatory compliance assessment.

- Kubernetes verification uses a local single-node cluster.
- Infrastructure high availability is not established.
- Kubernetes NetworkPolicy enforcement is not verified.
- A complete fresh installation with empty persistent volumes is not verified.
- Azure infrastructure is prepared but has not been deployed.
- The C# Integration Service is not included in the Azure deployment templates.
- FHIR R4 support covers selected resources and experimental profiles, not full FHIR conformance.

## 10. Related Documentation

- [Main project README](../README.md)
- [RabbitMQ integration](rabbitmq-integration.md)
- [Notification Service](../carebridge-notification-service/README.md)
- [Audit Service](../carebridge-audit-service/README.md)
- [C# Integration Service](integration-service.md)
