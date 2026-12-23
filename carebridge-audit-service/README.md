# CareBridge Audit Service

An independent event-driven microservice responsible for recording audit events within the CareBridge distributed integration platform.

## Responsibilities

- Consume integration events from RabbitMQ.
- Validate incoming event metadata.
- Persist immutable audit records in a dedicated PostgreSQL database.
- Prevent duplicate audit records using unique event identifiers.
- Provide protected, read-only REST access to recorded audit events.
- Recover from temporary messaging and database processing failures.

## Technology Stack

- Java 21
- Quarkus
- PostgreSQL
- Hibernate ORM with Panache
- Flyway
- RabbitMQ
- Keycloak and OpenID Connect
- Micrometer and Prometheus
- JUnit 5 and REST Assured

## Architecture

```mermaid
flowchart LR
    API[CareBridge API] --> OUTBOX[Transactional Outbox]
    OUTBOX --> RMQ[RabbitMQ]
    RMQ --> QUEUE[Audit Queue]
    QUEUE --> CONSUMER[Audit Consumer]
    CONSUMER --> DB[(Audit PostgreSQL)]
    ADMIN[Administrator] --> REST[Audit REST API]
    KC[Keycloak] -. Authentication .-> REST
    REST --> DB
    PROM[Prometheus] --> METRICS[Management Metrics]
    METRICS --- CONSUMER
    GRAFANA[Grafana] --> PROM
```

The Audit Service owns its database and does not directly access the databases of other CareBridge services.

## Audit Records

Recorded event metadata includes:

- Internal record identifier
- Event UUID
- Event type
- Aggregate type and identifier
- RabbitMQ routing key
- Source service
- Healthcare unit identifier
- Recording timestamp

Audit records are immutable through the application interface.

## Reliability and Failure Recovery

The service implements:

- Idempotent event processing.
- Manual message acknowledgement after successful database processing.
- Automatic consumer recovery.
- Exponential retry backoff with configurable jitter.
- Protection against duplicate persistence following message redelivery.
- Recovery testing for failures occurring after database commit but before broker acknowledgement.

The messaging architecture follows an at-least-once delivery approach. Exactly-once message delivery is not guaranteed.

## Security

The read-only Audit REST API is protected using Keycloak and OpenID Connect.

- Required realm role: ADMIN
- OIDC client: carebridge-audit-service
- Expected token audience: carebridge-audit-service
- Realm: carebridge

Authentication and authorization are enforced by the backend independently of the frontend.

## Local Configuration

| Environment variable | Default |
| --- | --- |
| AUDIT_HTTP_HOST | 127.0.0.1 |
| AUDIT_HTTP_PORT | 8082 |
| AUDIT_DB_USER | carebridge_audit_user |
| AUDIT_DB_PASSWORD | Required |
| AUDIT_DB_URL | jdbc:postgresql://127.0.0.1:5432/carebridge_audit_db |
| RABBITMQ_HOST | 127.0.0.1 |
| RABBITMQ_PORT | 5672 |
| RABBITMQ_USER | carebridge |
| RABBITMQ_PASSWORD | Required |
| AUDIT_CONSUMER_ENABLED | false |
| AUDIT_SCHEDULER_ENABLED | true |
| AUDIT_RETRY_INITIAL_DELAY_MS | 5000 |
| AUDIT_RETRY_MAX_DELAY_MS | 300000 |
| AUDIT_RETRY_MULTIPLIER | 2.0 |
| AUDIT_RETRY_JITTER | 0.2 |
| OIDC_AUTH_SERVER_URL | http://localhost:8180/realms/carebridge |

Configure the required PostgreSQL databases, RabbitMQ infrastructure, and Keycloak realm before starting the service.

Passwords must be supplied through environment variables and must not be committed to Git.

The consumer must be explicitly enabled when event processing is required.

## Running Locally

From the Audit Service directory, using a terminal with the required environment variables:

```powershell
mvn quarkus:dev '-Ddebug=false' '-Dquarkus.http.port=8082'
```

Application URL:

http://localhost:8082

Development metrics endpoint:

http://localhost:9102/q/metrics

Flyway applies database migrations during application startup.

## Automated Testing

The regular test suite uses a dedicated PostgreSQL test database:

`carebridge_audit_test_db`

Run the regular tests using:

```powershell
$env:AUDIT_DB_USER = "carebridge_audit_user"
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\run-tests.ps1
```

The database password must already be configured.

### Verified Results

Regular regression tests completed on December 23, 2026:

| Result | Count |
| --- | ---: |
| Passed | 226 |
| Failures | 0 |
| Errors | 0 |
| Skipped | 0 |

Dedicated integration tests also cover messaging reliability and commit-before-acknowledgement recovery.

The GitHub Actions backend workflow successfully completed for commit `642f7a6`, including the configured integration test stage.

## Integration Test Results

The GitHub Actions backend workflow on December 23, 2026 verified 26 integration tests in addition to the 226 regular tests.

| Test category | Passed | Failures | Errors | Skipped |
| --- | ---: | ---: | ---: | ---: |
| Regular tests | 226 | 0 | 0 | 0 |
| Integration tests | 26 | 0 | 0 | 0 |
| **Total** | **252** | **0** | **0** | **0** |

### Failure Recovery Scenarios

| Scenario | CI test execution time |
| --- | ---: |
| Broker interruption during active consumption | 16.360 s |
| Automatic database processing recovery | 1.257 s |
| Broker recovery | 5.942 s |
| Failure after database commit but before ACK | 12.550 s |
| Database processing recovery | 0.254 s |
| Duplicate event processing | 0.641 s |
| Scheduler-based recovery | 13.720 s |

These values represent complete test execution times reported by Maven Failsafe, not isolated recovery latency or production performance benchmarks.

[Verified GitHub Actions run](https://github.com/hossein2551/CareBridge/actions/runs/51386855314)

## Monitoring

Micrometer exposes application metrics for Prometheus.

The shared Grafana dashboard provides visibility into:

- Service availability
- HTTP request rate
- Average response time
- HTTP server errors
- CPU usage
- JVM heap memory
- Active database connections
- JVM threads

The management interface is configured for local development and is not intended for unrestricted production exposure.

## Current Limitations

- This is a learning and portfolio project using synthetic data.
- Audit records are not a complete clinical or regulatory audit trail.
- Application-level immutability does not provide cryptographic tamper protection.
- Exactly-once message delivery is not guaranteed.
- Production deployment, security hardening, and compliance assessment are outside the current implementation.
- Automated authorization tests do not replace complete end-to-end authentication verification.

## Related Documentation

- [CareBridge platform](../README.md)
- [RabbitMQ integration](../docs/rabbitmq-integration.md)
- [Notification Service](../carebridge-notification-service/README.md)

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
