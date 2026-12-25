# Resilience and Fault Tolerance

CareBridge uses SmallRye Fault Tolerance, the Transactional Outbox
pattern and RabbitMQ publisher confirms to handle temporary failures.

## Circuit Breaker

The API publisher uses a circuit breaker with:

- Request volume threshold: 3
- Failure ratio: 100%
- Open-state delay: 10 seconds
- Half-open success threshold: 1

Broker I/O errors, publisher confirm timeouts and shutdown signals
contribute to the circuit breaker failure threshold.

Circuit breaker rejections are classified as transient failures.
Affected outbox events remain pending and are retried using the
existing exponential backoff and jitter policy.

## Bulkhead

The publisher allows at most two concurrent invocations per
application instance. Additional invocations are rejected and
classified as transient failures.

This limits concurrent publishing operations without introducing
another independent retry mechanism.

## Timeout Handling

RabbitMQ connection and publisher confirm timeouts are configured
separately. The default timeout for each is five seconds.

A publisher confirm timeout does not prove that the broker failed
to receive the message. Retries therefore preserve the event UUID,
allowing consumers to detect duplicate deliveries.

These timeouts do not constitute an end-to-end operation deadline.

## Failure Isolation

The NGINX API Gateway routes Core API and Audit Service requests
independently.

An unavailable upstream can return HTTP 502 or 504 while requests
to the other service continue to succeed.

Gateway health represents gateway liveness, not the availability
of every upstream service.

## Automated Verification

The resilience tests cover:

- Circuit breaker activation and recovery.
- Bulkhead concurrency limits.
- Transient failure classification.
- Publisher confirm timeout handling.
- Stable event identifiers across publishing attempts.
- Real RabbitMQ outage and subsequent event recovery.
- Gateway failure isolation and upstream recovery.

The RabbitMQ fault injection test creates eight synthetic
appointments while the broker is unavailable.

It verifies that the circuit breaker rejects publishing attempts,
all eight events remain pending, and every event is subsequently
published and persisted by both consumer services.

Local verification confirmed:

| Measurement | Result |
|---|---:|
| Published events | 8/8 |
| Notification records | 8/8 |
| Audit records | 8/8 |
| Missing events | 0 |
| Duplicate persisted records | 0 |

## Continuous Integration

The Authenticated E2E CI workflow includes:

- scripts/test-outbox-health-recovery.ps1
- scripts/test-circuit-breaker-recovery.ps1
- scripts/test-gateway-recovery.ps1

These tests use real Docker containers, PostgreSQL databases,
RabbitMQ, Keycloak and authenticated HTTP requests.

## Limitations

CareBridge provides at-least-once event delivery with idempotent
consumer processing, not exactly-once message delivery.

Circuit breaker and bulkhead state are local to each application
instance.

The controlled fault injection results do not guarantee zero
message loss under every possible infrastructure failure.

Gateway failure isolation does not provide redundant service
instances or automatic failover.