# Performance Testing

## Test environment

- Grafana k6 1.0.0
- Docker Compose environment
- Java 21 and Quarkus
- PostgreSQL 18
- Nginx API Gateway
- Keycloak authentication
- Synthetic healthcare data

## Workload

The test uses authenticated read requests through the API Gateway.

Endpoints:

- GET /api/patients
- GET /api/audit/events?offset=0&limit=10

Configuration:

- Constant arrival rate: 5 iterations per second
- Two HTTP requests per iteration
- Target throughput: 10 requests per second
- Duration: 60 seconds
- Preallocated virtual users: 5
- Maximum virtual users: 20

## Measured results

Test date: 2026-12-25

| Metric | Initial run | Controlled rerun |
|---|---:|---:|
| HTTP requests | 574 | 600 |
| Successful requests | 563 | 600 |
| Average latency | 209.54 ms | 17.48 ms |
| Median latency | 23.43 ms | 10.59 ms |
| p95 latency | 752.45 ms | 32.03 ms |
| p99 latency | 5000 ms | 232.87 ms |
| Throughput | 9.56 req/s | 10.00 req/s |
| Failure rate | 1.91% | 0.00% |
| Dropped iterations | 14 | 0 |
| Threshold result | FAIL | PASS |

## Investigation

The initial run experienced 11 Audit API request timeouts.

Two unrelated collector containers were temporarily stopped
before repeating the test. The application had also received
traffic during the initial run.

The second run passed all original thresholds without changes
to application code or performance requirements.

Average latency decreased by approximately 91.7%.

Resource contention and application warm-up are possible
contributing factors, but their individual effects have not
been isolated.

## Limitations

These measurements represent a controlled local workload,
not production capacity or a service-level agreement.

The test covers authenticated read operations only.
It does not establish maximum throughput, sustained capacity,
write performance or cold-start performance.

## Test implementation

scripts/k6/authenticated-reads.js
