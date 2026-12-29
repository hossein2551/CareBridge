# CareBridge Notification Service

An independent, event-driven service that processes appointment
events from the CareBridge API through RabbitMQ.

The service demonstrates asynchronous communication, database
isolation, idempotent event processing, and automatic recovery
from temporary infrastructure failures.

This is a portfolio and learning project. Notifications are
simulated database records. No real emails or SMS messages are sent.
Only fictional data should be used.

## Technology stack

| Component | Technology |
| --- | --- |
| Language | Java 21 |
| Framework | Quarkus 3.40.1 |
| Messaging | RabbitMQ 4.2.9, AMQP |
| Messaging client | RabbitMQ Java Client 5.38.0 |
| Database | PostgreSQL |
| Database migrations | Flyway |
| Persistence | Hibernate ORM with Panache |
| Validation | Jakarta Bean Validation |
| Scheduling | Quarkus Scheduler |
| Testing | JUnit 5, Mockito, Quarkus Test |
| Infrastructure | Docker and Docker Compose |

## Architecture

```text
CareBridge API
      |
      v
Transactional Outbox
      |
      v
RabbitMQ Topic Exchange
      |
      v
carebridge.notification
      |
      v
Notification Consumer
      |
      v
Event Validation
      |
      v
Idempotent Database Transaction
      |
      v
Notification PostgreSQL Database
      |
      v
RabbitMQ Acknowledgement
```

The service runs independently from the main API and uses
its own PostgreSQL database and database role.

It does not directly access the patient or appointment
tables owned by the CareBridge API.

## Event contract

The service currently handles AppointmentCreated events.

| Property | Expected value |
| --- | --- |
| Exchange | carebridge.events |
| Queue | carebridge.notification |
| Routing key | appointment.created |
| Message type | AppointmentCreated |
| Message ID | Event UUID |
| Content type | application/json |
| Content encoding | UTF-8 |

Example synthetic event payload:

```json
{
  "appointmentId": 101,
  "healthcareUnitId": 2,
  "appointmentTime": "2027-01-15T10:00:00",
  "status": "SCHEDULED"
}
```

The event UUID is provided through the AMQP message ID.

The payload does not contain patient names, personal identity
numbers, contact details, or medical information.

## Event processing

The consumer validates message metadata and the event payload
before attempting to store a notification.

Processing includes:

- Validation of the event UUID and message type.
- Validation of the routing key and JSON payload.
- Validation of appointment identifiers and timestamps.
- Transactional insertion of notification records.
- Duplicate detection using a unique event ID.
- Detection of conflicting payloads for existing event IDs.
- Manual acknowledgement after successful processing.

### Idempotency

PostgreSQL enforces a unique constraint on event_id.

The processing service uses INSERT ON CONFLICT DO NOTHING
to handle repeated deliveries, including concurrent attempts.

When an event already exists, the stored notification is
compared with the incoming event.

An identical event is treated as a duplicate.
A conflicting event is treated as a permanent failure.

This provides idempotent notification persistence for the
supported event contract. It does not guarantee exactly-once
message delivery.

### Acknowledgement and recovery

Messages are acknowledged only after the database transaction
has completed successfully.

If the database transaction commits but the broker connection
fails before acknowledgement, RabbitMQ may deliver the event
again.

The unique event ID prevents the same notification from being
inserted twice.

## Failure handling

The consumer distinguishes successful processing, duplicate
events, temporary failures, and permanent failures.

Temporary failures pause consumption and trigger recovery
attempts using exponential backoff and jitter.

The scheduler checks whether the consumer is ready to restart.

Permanent failures pause consumption and require intervention.
Dead-letter routing and administrative replay are planned
for later development phases.

### Consumer states

| State | Description |
| --- | --- |
| STOPPED | Consumer is not running |
| RUNNING | Consumer is receiving messages |
| RETRY_WAIT | Consumer is waiting before another recovery attempt |
| PERMANENT_FAILURE | Consumer is paused after a permanent failure |
| SHUTDOWN | Consumer has been stopped for application shutdown |

## Database isolation

The service uses the following local databases:

| Environment | Database |
| --- | --- |
| Development | carebridge_notification_db |
| Testing | carebridge_notification_test_db |

Database role: carebridge_notification_user

The notification database contains notification records,
event identifiers, appointment references, processing status,
and timestamps.

Flyway manages the database schema.

The notification database role does not require access to
the main CareBridge application databases.

Development and test databases currently use the same
notification database role. Separate roles would provide
stronger isolation in a production environment.

## Configuration

| Environment variable | Default |
| --- | --- |
| NOTIFICATION_HTTP_HOST | 127.0.0.1 |
| NOTIFICATION_HTTP_PORT | 8081 |
| NOTIFICATION_DB_USER | carebridge_notification_user |
| NOTIFICATION_DB_PASSWORD | Required |
| NOTIFICATION_DB_URL | jdbc:postgresql://127.0.0.1:5432/carebridge_notification_db |
| RABBITMQ_HOST | 127.0.0.1 |
| RABBITMQ_PORT | 5672 |
| RABBITMQ_USER | carebridge |
| RABBITMQ_PASSWORD | Required |
| NOTIFICATION_CONSUMER_ENABLED | false |
| NOTIFICATION_SCHEDULER_ENABLED | true |
| NOTIFICATION_SCHEDULER_INTERVAL | 1s |
| NOTIFICATION_RETRY_INITIAL_DELAY_MS | 5000 |
| NOTIFICATION_RETRY_MAX_DELAY_MS | 300000 |
| NOTIFICATION_RETRY_MULTIPLIER | 2.0 |
| NOTIFICATION_RETRY_JITTER | 0.2 |

The consumer must be explicitly enabled.

Passwords are supplied through environment variables and
must not be committed to version control.

## Running locally

### Prerequisites

- Java 21 and Maven.
- PostgreSQL with the required databases and database role.
- Docker Desktop and Docker Compose.
- Configured RabbitMQ infrastructure.

Create the notification development and test databases
before starting the service. Assign ownership to the
notification database role and restrict unnecessary access.

See the [RabbitMQ integration guide](../docs/rabbitmq-integration.md)
for broker setup.

### Start the service

From the repository root in PowerShell:

```powershell
$env:NOTIFICATION_DB_USER = "carebridge_notification_user"

$securePassword = Read-Host "Notification database password" -AsSecureString

$env:NOTIFICATION_DB_PASSWORD = (
    New-Object System.Net.NetworkCredential("", $securePassword)
).Password

$env:RABBITMQ_USER = "carebridge"

$securePassword = Read-Host "RabbitMQ password" -AsSecureString

$env:RABBITMQ_PASSWORD = (
    New-Object System.Net.NetworkCredential("", $securePassword)
).Password

$env:NOTIFICATION_CONSUMER_ENABLED = "true"

docker compose up -d --wait rabbitmq

cd carebridge-notification-service

powershell.exe -NoProfile -ExecutionPolicy Bypass -File ".\run-dev.ps1"
```

The service is available at:

- Application: http://localhost:8081
- Health: http://localhost:8081/q/health
- Readiness: http://localhost:8081/q/health/ready
- Liveness: http://localhost:8081/q/health/live

These health endpoints do not by themselves establish
end-to-end message delivery or consumer readiness.

## Testing

Regular tests use the dedicated notification test database.
The RabbitMQ consumer and scheduler are disabled by default
during regular testing.

Run the regular test suite from the service directory:

```powershell
powershell.exe -NoProfile -ExecutionPolicy Bypass -File ".\run-tests.ps1"
```

Messaging integration tests use an isolated RabbitMQ broker
on port 5673.

Some integration tests deliberately stop and restart this
isolated broker. They must not be directed at the main
development broker or a production system.

### Regression test results

Recorded on December 19, 2026.

| Test suite | Passed | Failed | Errors | Skipped |
| --- | ---: | ---: | ---: | ---: |
| Regular notification tests | 168 | 0 | 0 | 0 |
| Notification integration tests | 27 | 0 | 0 | 0 |
| Total | 195 | 0 | 0 | 0 |

The suites were executed separately.

The 36 notification test classes cover event validation,
database persistence, concurrent duplicate processing,
connection management, acknowledgement handling, retry
policies, consumer lifecycle management, and recovery.

### Observed recovery results

| Scenario | Observed recovery time |
| --- | ---: |
| Controlled database write failure | 1.091 seconds |
| Broker outage with a pending message | 17.232 seconds |
| Broker outage while consumer was active | 14.589 seconds |
| Recovery using the actual Quarkus scheduler | 10.987 seconds |
| Broker failure after database commit and before ACK | 11.427 seconds |

These measurements come from individual controlled local
integration tests. They are not production benchmarks.

The database failure scenario simulated an INSERT failure,
not a complete PostgreSQL server outage.

Several tests invoked the scheduler maintenance method
directly. A separate integration test verified recovery
using the actual Quarkus scheduler.

The commit-before-ACK recovery test observed two processing
attempts for one published event and exactly one persisted
notification record.

## Current limitations

- Notifications are simulated rather than delivered externally.
- Only AppointmentCreated events are currently supported.
- Exactly-once message delivery is not guaranteed.
- Dead-letter queues and administrative replay are not implemented.
- Permanent failures currently pause consumption.
- Retry scheduling state is maintained in memory.
- A complete authenticated REST-to-consumer end-to-end test
  has not yet been completed.
- Local messaging uses shared broker credentials without TLS.
- Production monitoring and deployment automation are incomplete.
- Unknown JSON fields are currently accepted.
- The UTF-8 content encoding metadata is validated, but strict
  byte-level UTF-8 validation has not been established.
- Recovery tests do not establish the absence of channel
  resource leaks under every possible failure condition.

This service demonstrates distributed systems concepts
in a controlled development environment. It is not intended
for production healthcare use.

## Related documentation

- [CareBridge project](../README.md)
- [RabbitMQ integration](../docs/rabbitmq-integration.md)
