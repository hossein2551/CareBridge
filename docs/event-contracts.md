# Event Contracts and Versioning

## AppointmentCreated version 1

Producer: carebridge-api

Consumers:

- carebridge-notification-service
- carebridge-audit-service

Exchange: carebridge.events

Routing key: appointment.created

## AMQP metadata

| Property | Contract |
|---|---|
| messageId | Canonical event UUID |
| type | AppointmentCreated |
| contentType | application/json |
| contentEncoding | UTF-8 |
| deliveryMode | 2 (persistent) |
| event-version | Integer 1 |

The event-version value is an AMQP header, not a JSON payload field.

## Payload contract

- [JSON Schema](../contracts/events/appointment-created-v1.schema.json)
- [Example payload](../contracts/events/appointment-created-v1.example.json)

The appointmentTime field represents a local date and time.
It must not be interpreted as a UTC timestamp.

## Compatibility rules

Messages without an event-version header are interpreted as version 1.

Byte, Short, Integer and Long representations of version 1
are accepted by Java consumers.

Unsupported versions and invalid version types are classified
as permanent failures and rejected through the existing
dead-letter mechanism.

Existing required fields must not be removed, renamed or
assigned incompatible meanings within version 1.

New optional fields may be introduced only after compatibility
with existing consumers has been verified.

Breaking changes require a new contract version.

Consumers must support a new version before producers start
publishing that version.

## Delivery and replay

Versioning does not change event UUIDs, routing keys,
Transactional Outbox behaviour or idempotency.

Dead-letter replay preserves the event-version header.

Replaying an unsupported version without upgrading the
consumer or correcting the message will result in rejection again.

## Verification

- 22 consumer version validation tests.
- One publisher metadata test.
- Two RabbitMQ version routing integration tests.

The integration tests use real RabbitMQ queues and message
handlers, with mocked persistence and test-controlled ACK/reject.

They verify legacy compatibility, explicit version 1,
unsupported version rejection and continued processing.

## Limitations

Only version 1 is currently implemented.

The JSON Schema documents the payload contract.
Runtime validation is implemented in the Java parsers.

The schema is not yet automatically validated against producer
output in CI. Cross-service contract validation remains a
separate verification task.
