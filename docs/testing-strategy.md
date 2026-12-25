# Advanced Testing Strategy

CareBridge uses multiple complementary testing layers to verify
business logic, integration contracts, infrastructure, security,
distributed recovery and application performance.

## Testing layers

| Layer | Technology | Purpose |
|---|---|---|
| Unit testing | JUnit 5, Mockito | Business logic and isolated components |
| Application testing | Quarkus Test, REST Assured | REST endpoints, persistence and authorization |
| Database integration | Testcontainers, PostgreSQL 18.4, Flyway | Fresh database migrations for all three backend services |
| Messaging integration | Testcontainers, RabbitMQ | Routing, dead-letter queues and message persistence |
| Contract testing | JSON Schema, NetworkNT | AppointmentCreated producer and consumer compatibility |
| API contracts | OpenAPI | REST API structure and documented operations |
| End-to-end testing | PowerShell, Docker Compose, Keycloak | Authenticated distributed workflows |
| Browser testing | Playwright, Chromium | Login, logout, patient registration and appointment booking |
| Performance testing | k6 | Authenticated patient and audit read operations |

## Database isolation

Each backend service has an independent PostgreSQL migration test.
Testcontainers starts a fresh database and verifies migration execution,
schema validation, required tables and repeat migration behavior.

Existing development databases are not modified by these container tests.

## Event contracts

The AppointmentCreated version 1 contract is stored in contracts/events.

The producer contract test creates an appointment through the actual
application services and validates the persisted outbox payload.

Consumer contract tests exercise the actual notification and audit
event parsers, including invalid input and unsupported event versions.

JSON Schema validation is performed during testing, not at runtime.

## Browser testing

Playwright verifies real Keycloak authentication, logout, protected
routes, healthcare unit creation, patient registration, appointment
booking and overlapping appointment rejection.

Authentication test screenshots, videos and traces are disabled
to reduce the risk of exposing credentials.

## Performance testing

The k6 workload executes five iterations per second for 60 seconds,
with two authenticated read requests per iteration.

Acceptance thresholds:

- HTTP failure rate below 1 percent.
- HTTP response time p95 below 500 ms.
- HTTP response time p99 below 1000 ms.
- All response status checks successful.
- Zero dropped iterations.

See performance-testing.md for measured results and limitations.

## Continuous integration

GitHub Actions runs backend tests using Maven Surefire and Failsafe.
The authenticated E2E workflow also runs Playwright and k6.

Continuous Delivery requires successful backend, frontend and
authenticated E2E workflows before publishing container images.

## Verified baseline

Commit e7fff82 produced 868 passing backend tests with zero failures,
errors or skipped tests. All four CI/CD workflows passed.

Three additional tests were subsequently restored and passed locally.
Their CI results must be verified before updating the baseline.

## Limitations

- Synthetic healthcare data only.
- Performance tests cover a limited read workload.
- Local measurements do not establish production capacity.
- Browser tests cover selected workflows, not every user interaction.
- Contract tests do not guarantee compatibility with every external system.
- These tests do not establish regulatory compliance.
