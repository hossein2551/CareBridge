# RabbitMQ Integration

## Overview

CareBridge implements an event-driven distributed healthcare integration platform with three independent backend services.

The messaging infrastructure uses RabbitMQ to support
asynchronous communication between the core API and
independent consumer services.

The current implementation includes reliable event
storage, automatic outbox publication, concurrent
event selection, message routing, publisher confirms,
idempotent notification and audit persistence, and automatic
publisher and consumer recovery after temporary failures.

The Notification Service is implemented as an independent
Quarkus application with its own PostgreSQL database.
The Audit Service is also implemented as an independent Quarkus application with its own PostgreSQL database.

## Architecture

```text
Quarkus REST API
       |
       v
PostgreSQL
  |-- appointments
  |-- outbox_events
       |
       v
Outbox Publisher Scheduler
       |
       v
RabbitMQ: carebridge.events
       |
       +--> carebridge.notification
       |           |
       |           v
       |    Notification Service
       |           |
       |           v
       |    Notification PostgreSQL Database
       |
       +--> carebridge.audit
                   |
                   v
            Audit Service
                   |
                   v
             Audit PostgreSQL Database
```

Appointment creation and outbox event storage are
performed within the same database transaction.

The Outbox Publisher automatically retrieves pending
events from PostgreSQL and publishes them to RabbitMQ.

Each event is processed in a separate database
transaction and marked as PUBLISHED after successful
broker confirmation.

The independent Notification Service consumes
AppointmentCreated events and stores simulated
notification records.

The independent Audit Service consumes integration events and persists immutable audit metadata in its own PostgreSQL database.

## Technologies

| Component | Technology |
| --- | --- |
| Message broker | RabbitMQ 4.2.9 |
| Messaging protocol | AMQP 0-9-1 |
| Java client | RabbitMQ Java Client 5.38.0 |
| Backend | Java 21 and Quarkus |
| Database | PostgreSQL |
| Database migrations | Flyway |
| Infrastructure | Docker Compose |
| Testing | JUnit 5, Mockito, Quarkus Test |
| Scheduling | Quarkus Scheduler |
| Persistence | Hibernate ORM with Panache |

## Transactional Outbox

When an appointment is created, an AppointmentCreated
event is stored in the outbox_events table.

The appointment and its corresponding event are
committed within the same database transaction.

If the transaction fails, both changes are rolled back.

Each outbox event contains a unique UUID, aggregate
information, event type, JSON payload, publication
status, timestamps, and retry-related fields.

The current appointment event payload does not include
patient names, patient identifiers, or personal identity
numbers.

All development and testing must use fictional data.

## Message Routing

RabbitMQ uses a durable topic exchange named
carebridge.events.

| Queue | Binding key |
| --- | --- |
| carebridge.notification | appointment.created |
| carebridge.audit | appointment.# |

Appointment creation events are routed to both queues.

Other matching appointment events are routed to the
audit queue. AppointmentUpdated routing has been tested
with synthetic messages, but the backend does not yet
produce this event.

Both queues are durable classic queues.

## Connection Management

The messaging package contains three main classes:

- RabbitMqConnectionFactory
- RabbitMqConnectionManager
- RabbitMqPublisher

The connection factory configures authentication,
connection timeouts, heartbeats, and automatic
connection recovery.

The connection manager creates connections lazily
and shares a connection between publishing operations.

Synchronized methods protect connection creation
and shutdown against concurrent access.

Temporary connection failures are handled through
the RabbitMQ client's automatic recovery mechanism.

Connections explicitly closed by the application
can be replaced when a new connection is requested.

The connection manager rejects new connection
requests after shutdown.

## Message Publishing

The publisher creates a separate channel for each
publishing operation.

Messages include:

- A unique event ID.
- An event type.
- A JSON payload.
- UTF-8 content encoding.
- Persistent delivery mode.

Publisher confirms are used to verify broker
acknowledgement.

Mandatory publishing is enabled to detect messages
that cannot be routed to any queue.

A successful publisher confirmation does not mean
that a consumer has processed the message.

## Automatic Outbox Publishing

The outbox package contains three main components
responsible for automatic event publication.

### OutboxRepository

The repository retrieves eligible pending events
using PostgreSQL row-level locking.

```sql
SELECT *
FROM outbox_events
WHERE status = 'PENDING'
  AND (
      next_retry_at IS NULL
      OR next_retry_at <= CURRENT_TIMESTAMP
  )
ORDER BY created_at ASC, id ASC
LIMIT :batchSize
FOR UPDATE SKIP LOCKED
```

The repository requires an active database transaction.

FOR UPDATE SKIP LOCKED allows concurrent transactions
to select different events without waiting for rows
already locked by another transaction.

Events are selected in creation-time order, with
the event ID used as a secondary ordering criterion.
Strict global publication order is not guaranteed
during concurrent processing.

### OutboxPublishingService

The publishing service processes one event in a
separate REQUIRES_NEW database transaction.

The publication workflow is:

1. Retrieve and lock an eligible pending event.
2. Resolve the RabbitMQ routing key.
3. Publish the event using its original UUID.
4. Wait for successful broker confirmation.
5. Mark the event as PUBLISHED.
6. Set the publication timestamp.
7. Commit the database transaction.

Publication outcomes are classified before the
database transaction completes.

- Successful publication marks the event as PUBLISHED.
- Transient failures keep the event PENDING and
  persist retry information.
- Permanent event failures mark the event as FAILED.
- Interrupted or unexpected failures roll back the
  transaction.

The original event UUID is preserved across attempts.

The database row remains locked during publication.

The currently supported outbox event type is
AppointmentCreated, mapped to appointment.created.

Unsupported event types are classified as permanent
failures and stored with FAILED status.

### OutboxPublisherScheduler

Quarkus Scheduler automatically invokes the
publishing service at configurable intervals.

Each scheduler execution processes up to the
configured number of events.

Processing stops when no eligible events remain,
a transient failure schedules a retry, or an
unexpected exception interrupts processing.

Permanent event failures do not block subsequent
eligible events within the configured batch size.

Concurrent executions of the scheduled method are
skipped within the same application instance.
PostgreSQL row-level locking protects event
selection across concurrent transactions.

Interrupted operations preserve the thread's
interrupted status.

### Publisher configuration

| Environment variable | Default | Purpose |
| --- | --- | --- |
| OUTBOX_PUBLISHER_ENABLED | true | Enable automatic publication |
| OUTBOX_PUBLISHER_INTERVAL | 5s | Scheduler execution interval |
| OUTBOX_PUBLISHER_BATCH_SIZE | 10 | Maximum events per execution |

Example PowerShell configuration:

```powershell
$env:OUTBOX_PUBLISHER_ENABLED = "true"
$env:OUTBOX_PUBLISHER_INTERVAL = "5s"
$env:OUTBOX_PUBLISHER_BATCH_SIZE = "10"
```

These variables must be available to the backend
process.

The scheduler and RabbitMQ integration are disabled
during regular backend tests.

Dedicated integration test profiles enable the
required components and use the isolated broker.

## Failure Recovery

When RabbitMQ becomes unavailable, unsuccessful
publication attempts leave events in PostgreSQL.

The scheduler attempts publication again during
later executions.

The RabbitMQ client supports automatic connection
recovery after temporary network or broker failures.

Once the connection becomes available, pending
events can be published without manually invoking
the publishing service.

### Persistent retry state

Transient publication failures update the following
fields in PostgreSQL:

- retry_count
- next_retry_at
- last_error

The event remains PENDING until an eligible retry
succeeds.

Retry information is committed within the same
transaction that locks and processes the event.

After successful publication, the event becomes
PUBLISHED. The publication timestamp is recorded,
the retry counter is preserved, and the next retry
timestamp and last error are cleared.

### Exponential backoff and jitter

OutboxRetryPolicy calculates retry delays using
exponential backoff with configurable random jitter.

| Failed attempt | Base delay | Delay with default jitter |
| --- | ---: | ---: |
| 1 | 5 s | 4-6 s |
| 2 | 10 s | 8-12 s |
| 3 | 20 s | 16-24 s |
| 4 | 40 s | 32-48 s |
| 5 | 80 s | 64-96 s |
| 6 | 160 s | 128-192 s |
| 7 and later | 300 s | 240-300 s |

The final delay is bounded by the configured maximum.

Jitter reduces the likelihood of simultaneous
retry attempts.

The scheduler selects only eligible pending events.
Actual publication may occur later due to scheduler
timing, batch limits, or broker availability.

Transient failures have no fixed retry limit.
Prolonged broker outages therefore do not cause
events to be abandoned solely because of retry count.

### Retry configuration

| Environment variable | Default |
| --- | ---: |
| OUTBOX_RETRY_INITIAL_DELAY_MS | 5000 |
| OUTBOX_RETRY_MAX_DELAY_MS | 300000 |
| OUTBOX_RETRY_MULTIPLIER | 2.0 |
| OUTBOX_RETRY_JITTER | 0.2 |

Invalid retry configuration is rejected during
retry policy initialization.

### Failure classification

| Failure category | Handling |
| --- | --- |
| Transient | Persist retry state and schedule another attempt |
| Permanent | Mark the event FAILED and continue processing |
| Interrupted | Preserve interrupt status and roll back |
| Unexpected | Roll back and propagate the exception |

IOException, TimeoutException, and RabbitMQ shutdown
exceptions are classified as transient failures.

Unsupported event types are classified as permanent
event failures.

Classification is based on the directly received
exception, not its complete cause chain.

### Permanent failure isolation

Permanently failed events are stored with FAILED
status and excluded from normal pending-event
selection.

Other eligible events can continue to be processed.

FAILED records are retained for investigation.
Administrative replay and consumer-side dead
letter queues remain future work.

Stored error descriptions contain the failure category
and exception class rather than complete exception
messages or event payloads.

### Delivery semantics

The implementation follows an at-least-once
publication approach.

RabbitMQ publication and PostgreSQL transaction
commit are separate operations.

If RabbitMQ confirms a message but the database
transaction fails before committing, the event
may be published again during a later execution.

The event UUID is preserved across publication
attempts and is used by both the Notification Service
and Audit Service for consumer-side deduplication.

Exactly-once delivery is not guaranteed.

## Independent Notification Service

The Notification Service runs separately from the
core API on localhost:8081 by default.

It consumes messages from carebridge.notification
using manual acknowledgements.

The service uses its own PostgreSQL development
and test databases and a separate database role.

### Event contract

| Property | Expected value |
| --- | --- |
| Exchange | carebridge.events |
| Queue | carebridge.notification |
| Routing key | appointment.created |
| Message type | AppointmentCreated |
| Message ID | Event UUID |
| Content type | application/json |
| Content encoding | UTF-8 |

The consumer validates message metadata and the
JSON payload before database processing.

The supported payload contains appointmentId,
healthcareUnitId, appointmentTime, and status.

No real patient data or contact information should
be included in development events.

### Consumer processing workflow

```text
RabbitMQ delivery
       |
       v
Metadata and payload validation
       |
       v
Transactional notification processing
       |
       v
Database commit
       |
       v
Manual RabbitMQ ACK
```

The database transaction must complete successfully
before the message is acknowledged.

### Consumer-side idempotency

The notifications table contains a unique constraint
on event_id.

The processing service uses PostgreSQL
INSERT ON CONFLICT DO NOTHING.

An existing notification is compared with the
incoming event.

Identical repeated events are treated as duplicates.
Conflicting payloads using the same event UUID are
treated as permanent failures.

Concurrent duplicate processing is covered by
automated database-backed tests.

This provides idempotent notification persistence,
not exactly-once message delivery.

### Consumer failure recovery

Temporary processing failures pause consumption.

The consumer closes its delivery channel and waits
before attempting recovery. Unacknowledged messages
can be requeued by RabbitMQ when the channel closes.

The consumer maintenance scheduler checks connection
health, channel cleanup, and retry eligibility.

Recovery attempts use exponential backoff and jitter.

| Environment variable | Default |
| --- | --- |
| NOTIFICATION_CONSUMER_ENABLED | false |
| NOTIFICATION_SCHEDULER_ENABLED | true |
| NOTIFICATION_SCHEDULER_INTERVAL | 1s |
| NOTIFICATION_RETRY_INITIAL_DELAY_MS | 5000 |
| NOTIFICATION_RETRY_MAX_DELAY_MS | 300000 |
| NOTIFICATION_RETRY_MULTIPLIER | 2.0 |
| NOTIFICATION_RETRY_JITTER | 0.2 |

Unlike the outbox publisher, consumer retry scheduling
state is currently maintained in memory.

Permanent failures pause consumption and require
intervention. Dead-letter queues and administrative
replay are not yet implemented.

### Recovery after commit and before acknowledgement

A database transaction and RabbitMQ acknowledgement
are separate operations.

If the notification transaction commits but the
broker connection fails before acknowledgement,
the event may be delivered again.

The commit-before-ACK integration test observed
two processing attempts for one published event
and exactly one persisted notification record.

The existing notification ID and processing timestamp
remained unchanged after duplicate processing.

### Database isolation

| Service | Development database | Test database |
| --- | --- | --- |
| Core API | carebridge_db | carebridge_test_db |
| Notification Service | carebridge_notification_db | carebridge_notification_test_db |
| Audit Service | carebridge_audit_db | carebridge_audit_test_db |

The notification service uses the database role
carebridge_notification_user.

The core API uses carebridge_user.

The Audit Service uses carebridge_audit_user.

Earlier local database access tests verified isolation between the Core API and Notification Service database roles. The Audit Service is configured with a separate database role and dedicated databases.

Development and test databases within each service
currently share the same database role.

See the [Notification Service README](../carebridge-notification-service/README.md)
for configuration, startup instructions, test results,
and implementation-specific limitations.

## Independent Audit Service

The Audit Service runs independently on localhost:8082 and consumes events from the carebridge.audit queue.

### Messaging configuration

| Property | Value |
| --- | --- |
| Exchange | carebridge.events |
| Queue | carebridge.audit |
| Binding key | appointment.# |
| Acknowledgement | Manual, after successful database processing |
| Development database | carebridge_audit_db |
| Test database | carebridge_audit_test_db |
| Database role | carebridge_audit_user |

### Processing guarantees

- Validation of incoming event metadata and payloads.
- Independent transactional persistence.
- Unique event identifiers for duplicate detection.
- Application-level immutable audit records.
- Automatic consumer recovery with exponential backoff and jitter.
- Recovery after database commit but before broker acknowledgement.

The Audit Service provides a protected, read-only REST interface with filtering and pagination. Access requires the ADMIN realm role and the configured Keycloak token audience.

### Consumer configuration

| Environment variable | Default |
| --- | --- |
| AUDIT_CONSUMER_ENABLED | false |
| AUDIT_SCHEDULER_ENABLED | true |
| AUDIT_SCHEDULER_INTERVAL | 1s |
| AUDIT_RETRY_INITIAL_DELAY_MS | 5000 |
| AUDIT_RETRY_MAX_DELAY_MS | 300000 |
| AUDIT_RETRY_MULTIPLIER | 2.0 |
| AUDIT_RETRY_JITTER | 0.2 |

The consumer must be explicitly enabled for local event processing.

See the [Audit Service README](../carebridge-audit-service/README.md) for startup instructions, security configuration, test results and limitations.

## Local Development

### Prerequisites

- Java 21
- Maven
- Docker Desktop
- Docker Compose with post_start and !override support
- PostgreSQL for the backend test suite

### Configure credentials

From the repository root, set the RabbitMQ credentials
in the current PowerShell session:

```powershell
$env:RABBITMQ_USER = "carebridge"

$securePassword = Read-Host "RabbitMQ password" -AsSecureString

$env:RABBITMQ_PASSWORD = (
    New-Object System.Net.NetworkCredential(
        "", $securePassword
    )
).Password
```

Use a strong local development password.

Never commit real credentials to Git.

The .env.example file documents the available
environment variables.

Docker Compose can load a local .env file, but this
does not automatically export its variables to Maven
or Java processes.

RabbitMQ credentials are initialized when a new data
volume is created. Changing environment variables
does not automatically change an existing broker
user's password.

### Start RabbitMQ

```powershell
docker compose up -d --wait --wait-timeout 180 rabbitmq
```

Local endpoints:

| Interface | Address |
| --- | --- |
| AMQP | 127.0.0.1:5672 |
| Management UI | http://localhost:15672 |

Both ports are bound to the local machine.

### Verify RabbitMQ

```powershell
docker compose ps

docker exec carebridge-rabbitmq rabbitmq-diagnostics -q ping

docker exec carebridge-rabbitmq rabbitmqctl list_queues name durable messages
```

The initialization script imports the required
exchange, queues, and bindings.

The healthcheck verifies broker availability,
resource alarms, and the required messaging topology.

## Isolated Integration Test Environment

Recovery and persistence tests use a separate
RabbitMQ container with its own data volume.

Start the test broker from the repository root:

```powershell
docker compose -p carebridge-recovery-test -f docker-compose.yml -f docker-compose.recovery-test.yml up -d --wait --wait-timeout 180 rabbitmq
```

| Interface | Address |
| --- | --- |
| Test AMQP | 127.0.0.1:5673 |
| Test Management UI | http://localhost:15673 |

Always use the separate carebridge-recovery-test
Compose project name.

The test environment is disposable and must not
contain valuable data.

The Core API, Notification Service and Audit Service messaging integration tests use the isolated broker on port 5673.

The main development broker remains on port 5672.

Recovery tests that stop or restart RabbitMQ must
only target the isolated test broker.

## Automated Testing

Run the regular backend tests from carebridge-api:

```powershell
mvn clean test "-Djunit.jupiter.execution.parallel.enabled=false"
```

RabbitMQ integration and automatic scheduling are
disabled in the regular Quarkus test profile.

Before running integration tests:

- Start the isolated RabbitMQ broker on port 5673.
- Keep the development broker separate from test operations.
- Configure the PostgreSQL test database.
- Configure the PostgreSQL and RabbitMQ credentials.
- Ensure the isolated queues and outbox test table
  contain no leftover test data.
- Ensure no independent consumers are using the
  isolated test queues.

Run the RabbitMQ and outbox integration tests separately:

```powershell
mvn --batch-mode package -DskipTests -DskipITs=true

mvn --batch-mode failsafe:integration-test failsafe:verify "-DskipITs=false" "-DfailIfNoTests=true" "-Dcarebridge.rabbitmq.host=127.0.0.1" "-Dcarebridge.rabbitmq.port=5673" "-Djunit.jupiter.execution.parallel.enabled=false"
```

The integration tests cover:

- Connection establishment and authentication.
- Invalid credentials.
- Missing configuration.
- Connection reuse.
- Concurrent connection requests.
- Connection replacement after explicit closure.
- Automatic recovery after broker restart.
- Shutdown during broker outages.
- Prevention of recovery after manager shutdown
  during a bounded observation period.
- Message routing.
- Publisher confirmations.
- Unroutable messages.
- Message metadata and JSON payload integrity.
- Publishing after broker recovery.
- Message persistence across controlled restarts.

Additional outbox tests cover:

- Transactional appointment and event storage.
- Rollback of appointment and outbox changes.
- Pending event selection and retry eligibility.
- Batch-size validation.
- Concurrent event selection without overlapping rows.
- Database lock release after transaction completion.
- Publication failure and timeout handling.
- Scheduler batch processing.
- Automatic publication to both RabbitMQ queues.
- Event preservation during controlled broker outages.
- Automatic publication after broker recovery.
- Event ID, routing key, metadata, and payload validation.
- Exponential backoff and jitter boundaries.
- Retry configuration validation.
- Transient and permanent failure classification.
- Persistent retry state and transaction rollback.
- Retry eligibility and prevention of premature retries.
- Permanent failure isolation.
- Preservation of event UUIDs across retries.
- Repeated publication failures during broker outages.
- Preservation of retry counters after recovery.

Tests that share the same broker or database state
must run sequentially.

### Integration test classes

| Test class | Test cases |
| --- | ---: |
| RabbitMqConnectionIT | 4 |
| RabbitMqConnectionManagerIT | 8 |
| RabbitMqRecoveryIT | 3 |
| RabbitMqPublisherIT | 4 |
| RabbitMqPublisherRecoveryIT | 1 |
| RabbitMqPublisherPersistenceIT | 1 |
| OutboxPublishingIT | 1 |
| OutboxPublishingRecoveryIT | 1 |
| OutboxSchedulerIT | 1 |
| OutboxSchedulerRecoveryIT | 1 |
| Total | 25 |

### Historical local regression test results

Historical local regression results recorded on
December 19, 2026:

| Test suite | Passed | Failures | Errors | Skipped |
| --- | ---: | ---: | ---: | ---: |
| Core API regular tests | 150 | 0 | 0 | 0 |
| Core API messaging and outbox integration tests | 25 | 0 | 0 | 0 |
| Core API packaged application integration test | 1 | 0 | 0 | 0 |
| Notification Service regular tests | 168 | 0 | 0 | 0 |
| Notification Service integration tests | 27 | 0 | 0 | 0 |
| Total | 371 | 0 | 0 | 0 |

The suites were executed separately across
74 test classes.

The packaged application integration test passed,
although the application process reported a non-zero
exit status during termination.

A scheduler warning was also observed near shutdown
during core integration testing.

The causes of these observations remain unconfirmed.

Keycloak was not running during the December 19 messaging
regression tests. These results do not constitute a
complete end-to-end authentication test.

Permanent failure isolation was tested using
database-backed tests with a mocked publisher and
scheduler unit tests.

### Latest verified CI results

GitHub Actions successfully validated all three backend services on December 23, 2026.

| Service | Regular tests | Integration tests | Total passed |
| --- | ---: | ---: | ---: |
| Core API | 150 | 26 | 176 |
| Notification Service | 168 | 27 | 195 |
| Audit Service | 226 | 26 | 252 |
| **Total** | **544** | **79** | **623** |

All tests passed with zero failures, errors or skipped tests.

The Core API integration suite includes 25 messaging and outbox tests and one packaged application integration test.

The CI workflow uses independent PostgreSQL test databases, isolated RabbitMQ infrastructure, application packaging, Maven Surefire and Maven Failsafe.

[Verified backend CI run](https://github.com/hossein2551/CareBridge/actions/runs/51386855314)

The results do not establish production reliability or complete authenticated end-to-end verification.

### Observed recovery and publication measurements

The following publisher measurements were recorded
during controlled local tests on December 17, 2026.
They are retained as historical test observations.

| Scenario | Observed time |
| --- | ---: |
| Publisher recovery | 8.79 s |
| Persistent message restart test | 7.85 s |
| Automatic publication of 7 events | 2.54 s |
| Automatic recovery of 5 events, standalone test | 35.31 s |
| Automatic recovery of 5 events, regression test | 26.90 s |
| Broker, connection, and healthcheck recovery | 20.09 s |

During the automatic scheduler recovery test,
all five synthetic events remained pending during
the outage and were subsequently published to both
queues without manual publication.

Both automatic recovery runs verified that all five
events survived the broker outage and were published
to both RabbitMQ queues without manual publication.

The standalone recovery run recorded 15 failed
publication attempts across five events.

The regression recovery run recorded 12 failed
publication attempts across five events.

Retry counters were preserved after publication.
Retry timestamps and stored errors were cleared.

No event loss or duplicate messages were observed
in these controlled scenarios during the bounded
verification period.

These measurements describe individual controlled
local test runs. They are not averages, benchmarks,
or production service-level guarantees.

The outbox-to-broker integration tests use synthetic
outbox records. A complete REST appointment creation
to RabbitMQ integration test remains future work.

### Notification Service integration tests

The notification regression included 168 regular
tests and 27 integration tests.

The integration tests covered connection management,
message consumption, duplicate processing, controlled
database failures, broker outages, automatic scheduler
recovery, and recovery after commit but before ACK.

The following measurements were recorded during
controlled local tests on December 19, 2026.

| Scenario | Observed recovery time |
| --- | ---: |
| Controlled database write failure | 1.091 s |
| Broker outage with a pending message | 17.232 s |
| Broker outage while consumer was active | 14.589 s |
| Recovery using the actual Quarkus scheduler | 10.987 s |
| Broker failure after database commit and before ACK | 11.427 s |

The database failure scenario used a controlled
INSERT failure rather than a complete PostgreSQL outage.

Several tests invoked the scheduler maintenance
method directly. A separate integration test used
the actual Quarkus scheduler.

These results describe individual controlled tests,
not production performance or availability guarantees.

### Audit Service integration tests

The Audit Service regression suite includes 226 regular tests and 26 integration tests.

Integration coverage includes:

- RabbitMQ connection management.
- Event consumption and database persistence.
- Duplicate event processing.
- Controlled database processing failures.
- Broker interruptions during active consumption.
- Scheduler-based recovery.
- Recovery after database commit but before acknowledgement.
- Message requeue behavior.

All 26 integration tests passed in the December 23, 2026 CI run.

Detailed test execution times are documented in the [Audit Service README](../carebridge-audit-service/README.md).

## Monitoring and Observability

The three Java backend services expose Micrometer metrics collected by Prometheus. The C# integration service exposes prometheus-net metrics.

Grafana provides a shared dashboard with eight panels covering service availability, HTTP traffic, response times, server errors, CPU, JVM memory, database connections and JVM threads.

All three Prometheus targets and all eight dashboard queries were verified during local development.

See the [system architecture](architecture.md) and [main project README](../README.md) for monitoring configuration.

Dedicated messaging metrics, distributed tracing, operational alerting and production monitoring hardening are not established by this implementation.

## Stop the Test Environment

From the repository root:

```powershell
docker compose -p carebridge-recovery-test -f docker-compose.yml -f docker-compose.recovery-test.yml down -v
```

This removes the isolated test environment and its
data volume.

Do not run down -v against the main development
environment unless its stored messages can be deleted.

## Current Limitations

The current implementation is a development and
portfolio demonstration.

The following features are not yet implemented:

- Administrative inspection and replay of failed events.
- Operational alerting for prolonged publication failures.
- External notification delivery through email or SMS.
- Complete authenticated REST-to-consumer end-to-end testing.
- Persistent consumer retry scheduling state.
- Dead letter queues.
- Distributed tracing and production-grade monitoring.
- Production-grade TLS and secret management.
- High availability across multiple broker nodes.

Publisher confirmations and durable queues improve
message reliability but do not guarantee exactly-once
delivery.

A connection failure before acknowledgement can leave
the publication outcome uncertain.

Persistent messages have been tested across controlled
broker restarts, not permanent disk failures.

The current connection manager handles explicit
application-initiated closure, but not every possible
permanent connection failure.

The notification consumer currently pauses consumption
after permanent event failures.

The recovery tests do not establish the absence of
channel resource leaks under every possible failure
condition.

Local messaging uses shared RabbitMQ credentials
without TLS.

Idempotent notification and audit persistence is implemented,
but exactly-once message delivery is not guaranteed.

CareBridge must not be used to store or process
real patient information.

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

## C# Integration Service

The independent .NET 10 integration service consumes
AppointmentCreated events from the Java API.

| Messaging component | Name |
| --- | --- |
| Source exchange | carebridge.events |
| Routing key | appointment.created |
| Consumer queue | carebridge.integration |
| Dead-letter exchange | carebridge.dead-letter |
| Dead-letter queue | carebridge.integration.dlq |
| Replay exchange | carebridge.replay.integration |

The consumer validates the event version, UUID, metadata and
JSON payload before transforming the event.

The original event UUID is preserved in the service-owned
PostgreSQL database. A unique database constraint prevents
duplicate integration records.

Successful deliveries are acknowledged after persistence.
Temporary processing failures trigger reconnection with
exponential backoff and jitter. Invalid messages are rejected
without requeueing and routed to the dead-letter queue.

Verified scenarios include:

- Java-to-C# distributed event delivery.
- Duplicate and concurrent event processing.
- Invalid event rejection and dead-letter routing.
- Temporary database write failure and automatic recovery.
- RabbitMQ interruption and recovery.
- Database commit followed by acknowledgement failure.
- Kubernetes outbox recovery across all consumers.
- Cross-language OpenTelemetry trace propagation.
- Authenticated E2E verification using GHCR release images.

Integration replay is supported through its dedicated broker
exchange. The existing administrative replay REST endpoint
supports the notification and audit queues only.

Delivery remains at-least-once. Exactly-once broker delivery
is not guaranteed.

## Historical cross-language test baseline

The earlier 623-test table records a historical Java baseline.

On December 27, 2026, the verified backend test results were:

| Platform | Passed | Failed | Errors | Skipped |
| --- | ---: | ---: | ---: | ---: |
| Java | 871 | 0 | 0 | 0 |
| C# | 114 | 0 | 0 | 0 |
| Total | 985 | 0 | 0 | 0 |

These totals cover the complete backend test suites, not only
RabbitMQ-specific tests.

See [C# Integration Service](integration-service.md)
for service configuration, API access and limitations.


## Advanced FHIR event contract extension

AppointmentCreated version 1 supports three optional
fields: patientId, appointmentStartUtc and appointmentEndUtc.

The fields must either all be present or all be absent.

Extended events enable the C# integration service to
produce a FHIR R4 Appointment representation.

Legacy events remain compatible with the original
transformation behavior.

The event contract remains version 1.

The phase 26 backend regression results were:

| Platform | Passed | Failed | Errors | Skipped |
| --- | ---: | ---: | ---: | ---: |
| Java | 1023 | 0 | 0 | 0 |
| C# | 139 | 0 | 0 | 0 |
| Total | 1162 | 0 | 0 | 0 |

These totals cover complete backend regression suites,
not exclusively RabbitMQ tests.

See [FHIR integration](fhir-integration.md).
