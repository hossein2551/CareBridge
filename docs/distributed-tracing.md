# Distributed Tracing and Structured Logging

## Overview

CareBridge uses OpenTelemetry and Jaeger to trace asynchronous
event processing across its four backend services.

The implementation connects authenticated HTTP requests,
transactional outbox events, RabbitMQ publishing attempts,
and downstream consumer processing.

## Trace propagation

1. An authenticated HTTP request creates an appointment.
2. The current W3C trace context is persisted in the outbox.
3. The outbox publisher restores the persisted context.
4. A producer span is created for the publishing attempt.
5. Trace context is injected into RabbitMQ message headers.
6. Notification and Audit extract the incoming context.
7. Each consumer creates a child span for message processing.

The event UUID connects the business event across all services.

## Resilience

Trace context survives asynchronous processing and broker outages.

Failed publishing attempts and successful retries are represented
by separate spans within the same distributed trace.

Existing transactional outbox, retry, circuit breaker,
bulkhead and idempotency mechanisms remain responsible
for reliable event delivery.

## Structured logging

All backend services support structured JSON console logging.

Messaging span-start log records contain explicit MDC traceId
and spanId values. Previous MDC values are restored after logging.

The added correlation records do not contain patient information,
authentication tokens or message payloads.

## Running with tracing enabled

Start the full environment using scripts/start-full.ps1.

Enable the tracing extension:

    docker compose -p carebridge-full -f docker-compose.full.yml -f docker-compose.tracing.yml up -d

Jaeger UI:

    http://localhost:16686

OTLP endpoints:

    gRPC: localhost:4317
    HTTP: localhost:4318

Tracing is disabled by default and enabled by the tracing
Compose override through OTEL_SDK_DISABLED=false.

## Automated verification

Run the distributed tracing test:

    ./scripts/test-distributed-tracing.ps1 -Gateway -BrokerOutage

Run distributed tracing and structured log correlation verification:

    ./scripts/test-log-correlation.ps1

The tests verify:

- HTTP-to-outbox trace propagation.
- Persisted trace context during RabbitMQ outages.
- Failed producer spans.
- Successful retries within the original trace.
- Producer-to-consumer parent-child relationships.
- Matching event UUIDs across services.
- Structured log correlation against actual Jaeger spans.
- Service recovery following broker restart.

The authenticated E2E workflow includes these checks.

## Limitations

- Jaeger uses local in-memory storage.
- The NGINX gateway forwards requests but does not create its own spans.
- Explicit log correlation covers instrumented messaging log records,
  not every existing application log statement.
- Production sampling, retention, access control and encrypted
  telemetry transport require additional configuration.
- Distributed tracing provides observability, not delivery guarantees.
- The environment uses synthetic healthcare data.

## Java-to-C# distributed tracing

The C# Integration Service extracts W3C trace context from
RabbitMQ message headers and creates a consumer span linked
to the Java producer span.

Cross-language verification covers the original event UUID,
trace identifiers, parent span, processing result and
acknowledgement action.

Normal delivery and controlled broker outage recovery were
verified using Jaeger. Structured C# logs were correlated
with the corresponding consumer span.

See [Integration Service](integration-service.md).
