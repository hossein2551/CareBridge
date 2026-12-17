# RabbitMQ Integration

## Overview

CareBridge is being extended from a modular healthcare
application into an event-driven distributed system.

The messaging infrastructure uses RabbitMQ to support
asynchronous communication between the backend and
future independent services.

The current implementation focuses on reliable event
storage, message routing, connection management,
publisher confirmations, and recovery after temporary
broker outages.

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
Outbox Publisher (planned)
       |
       v
RabbitMQ: carebridge.events
       |
       +--> carebridge.notification
       |
       +--> carebridge.audit
```

Appointment creation and outbox event storage are
performed within the same database transaction.

The RabbitMQ publisher has been implemented and tested
independently. Automatic publication of stored outbox
events will be implemented in the next development phase.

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
| Testing | JUnit 5 |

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

Some integration tests use the development broker
on port 5672. Tests that stop or restart RabbitMQ
use the isolated broker on port 5673.

## Automated Testing

Run the regular backend tests from carebridge-api:

```powershell
mvn clean test
```

RabbitMQ integration is disabled in the regular
Quarkus test profile.

Run the RabbitMQ integration tests separately:

```powershell
mvn "-Dtest=RabbitMqConnectionIT,RabbitMqConnectionManagerIT,RabbitMqRecoveryIT,RabbitMqPublisherIT,RabbitMqPublisherRecoveryIT,RabbitMqPublisherPersistenceIT" "-Djunit.jupiter.execution.parallel.enabled=false" test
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

Tests that share the same broker must run sequentially.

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

- Automatic publication of stored outbox events.
- Application-level retry with exponential backoff.
- Independent notification and audit services.
- Consumer-side idempotency and deduplication.
- Dead letter queues.
- Distributed monitoring and tracing.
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

CareBridge must not be used to store or process
real patient information.