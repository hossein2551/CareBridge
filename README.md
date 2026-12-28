# CareBridge 2.0

**Distributed healthcare integration platform | Java 21 | C# .NET 10 | HL7 FHIR R4 | Kubernetes**

CareBridge is a full-stack software engineering portfolio project
that demonstrates how independent healthcare services can communicate
securely and reliably through REST APIs and asynchronous messaging.

The platform combines healthcare administration, event-driven
architecture, cross-language interoperability, automated testing,
container orchestration and secure software delivery.

> CareBridge uses fictional healthcare data. It is not a certified
> medical system and must not be used with real patient information.

## Project Highlights

| Engineering area | Implementation |
| --- | --- |
| Distributed architecture | Four independent backend services |
| Backend development | Java 21, Quarkus, C#, ASP.NET Core .NET 10 |
| Frontend development | Vue 3, TypeScript, Nginx |
| Data ownership | Four independent PostgreSQL databases |
| System integration | RabbitMQ, versioned event contracts, HL7 FHIR R4 |
| Reliability | Transactional Outbox, retries, idempotency, dead-letter queues |
| Security | Keycloak, JWT, RBAC, healthcare unit access control |
| Observability | Prometheus, Grafana, OpenTelemetry, Jaeger |
| Container orchestration | Docker Compose and Kubernetes |
| Cloud infrastructure | Azure Bicep templates and deployment preparation |
| DevSecOps | CodeQL, Gitleaks, Trivy, CycloneDX SBOM |
| CI/CD | Eight CI workflows and one Continuous Delivery workflow |

## Verified Engineering Results

### Automated test baseline

Verified on December 27, 2026.

Release commit: `8cec9e4949fe647c5a93390186a1b796ed252b21`.

| Service | Passed tests |
| --- | ---: |
| Java Core API | 426 |
| Java Notification Service | 262 |
| Java Audit Service | 335 |
| C# Integration Service | 139 |
| **Total** | **1162** |

- Zero test failures, errors or skipped tests.
- Eight successful CI workflows.
- Five published container images.
- Zero HIGH or CRITICAL findings in the container vulnerability reports.
- Six SBOM reports containing 1,548 component entries.
- Authenticated direct and gateway end-to-end verification.
- Distributed Java-to-C# event processing and FHIR interoperability.

Verification evidence:

- [Java Backend CI](https://github.com/hossein2551/CareBridge/actions/runs/52169161069)
- [.NET Integration CI](https://github.com/hossein2551/CareBridge/actions/runs/52169161168)
- [Authenticated E2E CI](https://github.com/hossein2551/CareBridge/actions/runs/52169161056)
- [Continuous Delivery](https://github.com/hossein2551/CareBridge/actions/runs/52169161034)

### Hardened application release

Verified on December 28, 2026.

Release commit: `ac4aa1690356cbf166c88899caf916cd879c364c`.

| Verification | Result |
| --- | --- |
| CI/CD workflows | 9/9 passed |
| Published application images | 5/5 |
| Kubernetes application rollouts | 5/5 passed |
| Non-root application containers | 5/5 verified |
| Dropped Linux capabilities | 5/5 verified |
| Privilege escalation prevention | 5/5 verified |
| Seccomp runtime filtering | 5/5 verified |
| Authenticated gateway E2E | Passed |
| Distributed Java-to-C# event delivery | Passed |
| FHIR R4 interoperability | Passed |

[Hardened release verification](https://github.com/hossein2551/CareBridge/actions/runs/52383253775)

These results demonstrate controlled engineering verification.
They do not establish production readiness, regulatory compliance
or the absence of all security vulnerabilities.

### Distributed system demonstration

The authenticated Kubernetes gateway demonstration passed
all 18 individual verification checks, including distributed
event delivery, Java-to-C# interoperability, FHIR R4
transformation and anonymous access rejection.

[Demonstration evidence](docs/evidence/distributed-demo.txt)

## System Architecture

CareBridge follows a distributed, event-driven architecture
with independent application lifecycles and database ownership.

```mermaid
flowchart TD
    USER[Healthcare Staff] --> WEB[Vue 3 Frontend]
    WEB <-->|OIDC| KC[Keycloak]
    WEB -->|REST / JWT| GW[Nginx API Gateway]
    GW --> API[Java Core API]
    GW --> AS[Java Audit Service]
    GW --> IS[C# Integration Service]
    API --> DB1[(Core PostgreSQL)]
    DB1 --> OUTBOX[Transactional Outbox Publisher]
    OUTBOX --> RMQ[RabbitMQ]
    RMQ --> NQ[Notification Queue]
    RMQ --> AQ[Audit Queue]
    RMQ --> IQ[Integration Queue]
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

| Component | Responsibility |
| --- | --- |
| Core API | Patients, healthcare units, appointments, authorization and event publication |
| Notification Service | Asynchronous processing of simulated notifications |
| Audit Service | Independent audit persistence and protected REST access |
| Integration Service | Event validation and FHIR R4 Appointment transformation |
| Web Gateway | Frontend delivery, API routing, rate limiting and security headers |
| RabbitMQ | Durable asynchronous event routing |
| Keycloak | Authentication and identity management |
| PostgreSQL | Independent relational storage for each backend service |

Services communicate through REST APIs and versioned event contracts.
Consumers never directly access the Core API database.

See [System Architecture](docs/architecture.md).

## Application Features

### Healthcare Administration

- Patient creation, editing, search, filtering and pagination.
- Healthcare unit management and patient relationships.
- Appointment scheduling and status management.
- Database-level appointment overlap protection.
- Dashboard with patient, healthcare unit and appointment statistics.
- Role-based permissions for administrators, doctors and nurses.
- Healthcare unit-based access restrictions.

### Distributed Systems and Reliability

- Transactional Outbox with atomic business and event persistence.
- Scheduled event publication with PostgreSQL row-level locking.
- Durable RabbitMQ queues and persistent messages.
- Publisher confirmations and manual consumer acknowledgements.
- Exponential retry backoff with jitter.
- Automatic broker connection recovery.
- Idempotent event processing using unique event identifiers.
- Recovery after database commit but before acknowledgement.
- Service-specific dead-letter queues.
- Administrative replay for notification and audit messages.
- Circuit breakers, bulkheads and timeout handling.

CareBridge uses at-least-once delivery semantics.
Duplicate delivery is possible, while idempotent persistence
prevents duplicate records for supported event contracts.

### HL7 FHIR R4 Interoperability

CareBridge provides a restricted, authenticated, read-only
FHIR R4 interface supporting:

- Patient resources.
- Organization resources.
- Appointment resources.
- Public CapabilityStatement metadata.
- Database-backed search and paginated searchset Bundles.
- Typed HAPI FHIR resource models.
- Experimental resource profiles and resource validation.
- OperationOutcome error responses.
- Healthcare unit-based authorization.
- UTC appointment time conversion.

The C# Integration Service consumes AppointmentCreated events
from the Java API and transforms them into FHIR R4 Appointment
resources using shared cross-language contracts.

No real external healthcare system receives these resources.

See [FHIR Integration](docs/fhir-integration.md) and
[Integration Service](docs/integration-service.md).

## Security Architecture

CareBridge implements application-level security through
Keycloak, OpenID Connect and JWT-based authorization.

- Role-based access control for ADMIN, DOCTOR and NURSE.
- Healthcare unit-based patient and appointment access restrictions.
- JWT issuer, audience, signature and expiration validation.
- Protected audit and integration REST endpoints.
- Backend authorization independent of frontend restrictions.
- Nginx rate limiting, security headers and request correlation.
- Restricted public gateway routes.
- Separate integration management endpoint.

### Container Hardening

All five application containers were verified in Kubernetes
with the following runtime security controls:

| Application | Runtime UID | Runtime GID |
| --- | ---: | ---: |
| Java Core API | 185 | 0 |
| Java Notification Service | 185 | 0 |
| Java Audit Service | 185 | 0 |
| C# Integration Service | 1654 | 1654 |
| Nginx Web Gateway | 101 | 101 |

- Non-root execution.
- All Linux capabilities dropped.
- Privilege escalation disabled.
- RuntimeDefault seccomp profile.

The Java containers retain GID 0.
Read-only root filesystems are not enforced.

Kubernetes NetworkPolicies are prepared and validated,
but effective runtime network isolation remains unverified.

See [Security Architecture](docs/security.md).

## Observability

CareBridge provides application monitoring, distributed tracing
and structured logging across all four backend services.

| Technology | Purpose |
| --- | --- |
| Micrometer | Java application metrics |
| prometheus-net | C# application metrics |
| Prometheus | Metrics collection |
| Grafana | Application monitoring dashboards |
| OpenTelemetry | Distributed instrumentation |
| Jaeger | Distributed trace visualization |
| W3C Trace Context | Cross-service trace propagation |
| Structured JSON logging | Request and event correlation |

Trace context propagation has been verified across REST requests,
transactional outbox publication, RabbitMQ messaging and
Java-to-C# event processing.

Controlled failure tests also verify trace context preservation
during broker outages and publishing retries.

See [Distributed Tracing](docs/distributed-tracing.md).

## Testing Strategy

The automated verification strategy includes:

- Unit and application regression tests.
- PostgreSQL integration tests.
- RabbitMQ integration and recovery tests.
- Authentication and authorization tests.
- Concurrent event processing tests.
- Transaction rollback and idempotency tests.
- Cross-language event contract tests.
- FHIR resource and interoperability tests.
- Authenticated distributed end-to-end tests.
- Playwright browser tests.
- k6 performance and gateway rate-limit tests.
- Kubernetes recovery and deployment verification.

Testing technologies include JUnit 5, Mockito, REST Assured,
Quarkus Test, Maven Surefire, Maven Failsafe, xUnit,
Playwright and k6.

See [Testing Strategy](docs/testing-strategy.md) and
[Performance Testing](docs/performance-testing.md).

## CI/CD and DevSecOps

GitHub Actions provides automated validation and versioned
container delivery through nine workflows.

| Workflow | Responsibility |
| --- | --- |
| Backend CI | Java tests, integration tests and packaging |
| Integration CI | C# tests and application validation |
| Frontend CI | Vue and TypeScript production build |
| Authenticated E2E CI | Distributed system and browser verification |
| CodeQL | Static security analysis |
| Secret Scanning | Gitleaks repository scanning |
| Kubernetes CI | Manifest and script validation |
| Azure Infrastructure CI | Infrastructure and deployment script validation |
| Continuous Delivery | Security gates, image builds, scanning and publication |

Continuous Delivery requires successful completion of the
eight preceding CI workflows for the same commit.

The delivery pipeline includes:

- CodeQL security gates.
- Trivy container vulnerability scanning.
- CycloneDX software bills of materials.
- Frontend dependency SBOM generation.
- OCI image source and revision metadata.
- Commit-specific container image tags.
- GitHub Container Registry publication.
- Published image manifest verification.

Five application images are published through GHCR:

| Application | Image |
| --- | --- |
| Core API | ghcr.io/hossein2551/carebridge-api |
| Notification | ghcr.io/hossein2551/carebridge-notification-service |
| Audit | ghcr.io/hossein2551/carebridge-audit-service |
| Integration | ghcr.io/hossein2551/carebridge-integration-service |
| Web | ghcr.io/hossein2551/carebridge-web |

Container publication is automated.
Production deployment is not automated or verified.

See [Continuous Delivery](docs/continuous-delivery.md) and
[DevSecOps](docs/devsecops.md).

## Technology Stack

| Layer | Technologies |
| --- | --- |
| Java backend | Java 21, Quarkus, Hibernate ORM, Panache, Maven |
| C# backend | C#, ASP.NET Core .NET 10, Clean Architecture, EF Core |
| Frontend | Vue 3, TypeScript, Pinia, Vue Router, Vite |
| Database | PostgreSQL, Flyway, EF Core migrations |
| Messaging | RabbitMQ, AMQP, JSON Schema |
| Healthcare interoperability | HL7 FHIR R4, HAPI FHIR |
| Identity and security | Keycloak, OpenID Connect, JWT, RBAC |
| API gateway | Nginx |
| API documentation | OpenAPI, Swagger UI |
| Monitoring | Micrometer, prometheus-net, Prometheus, Grafana |
| Distributed tracing | OpenTelemetry, Jaeger, W3C Trace Context |
| Infrastructure | Docker, Docker Compose, Kubernetes |
| Cloud infrastructure | Microsoft Azure, Bicep |
| Automation | PowerShell, GitHub Actions, GHCR |
| Security scanning | CodeQL, Gitleaks, Trivy, CycloneDX |

## Deployment Options

| Environment | Implementation | Verification |
| --- | --- | --- |
| Local development | Individual services | Verified |
| Docker Compose | Complete distributed environment | Verified locally |
| Kubernetes | Five application deployments and persistent infrastructure | Verified on Docker Desktop |
| Microsoft Azure | Bicep infrastructure and deployment scripts | Local and CI validation; no live deployment |

## Getting Started

### Prerequisites

- Git.
- Docker Desktop and Docker Compose.
- PowerShell.
- Sufficient available memory for the distributed environment.
- Java 21, Maven, Node.js and .NET 10 SDK for native development.

### Clone the Repository

    git clone --branch feature/carebridge-v2 https://github.com/hossein2551/CareBridge.git
    cd CareBridge

### Option 1: Docker Compose

Start the complete local environment from the repository root:

    powershell -NoProfile -ExecutionPolicy Bypass -File scripts/start-full.ps1

Restart using existing images:

    powershell -NoProfile -ExecutionPolicy Bypass -File scripts/start-full.ps1 -SkipBuild

| Component | Local address |
| --- | --- |
| Web application and gateway | http://localhost:5174 |
| Core API | http://localhost:8181 |
| Notification Service | http://localhost:8182 |
| Audit Service | http://localhost:8183 |
| Integration Service | http://localhost:8184 |
| Keycloak | http://localhost:8280 |
| RabbitMQ Management | http://localhost:15674 |
| Prometheus | http://localhost:9091 |
| Grafana | http://localhost:3002 |

Create a development user in the imported CareBridge Keycloak realm
and assign the appropriate realm role.

Non-administrative healthcare staff also require healthcare
unit assignments.

Local credentials are stored in the ignored .env.full.local file.
Never commit or share this file.

See [Full Docker Environment](docs/docker-environment.md)
for configuration and verification instructions.

### Option 2: Kubernetes

Enable Kubernetes in Docker Desktop and ensure kubectl
can communicate with the local cluster.

From the repository root:

    .\scripts\start-kubernetes.ps1

Open separate terminals for local access:

    kubectl -n carebridge port-forward --address 127.0.0.1 service/web 5174:80

    kubectl -n carebridge port-forward --address 127.0.0.1 service/keycloak 8280:8080

Open http://localhost:5174.

The Kubernetes environment includes:

- Five independent application deployments.
- Four PostgreSQL StatefulSets.
- Persistent RabbitMQ and Keycloak infrastructure.
- ConfigMaps, Secrets and health probes.
- Horizontal API scaling.
- Rolling updates and deployment rollback.
- Persistent volumes and application recovery.
- Hardened application container security contexts.

Authenticated end-to-end verification requires a configured
E2E service account and the KUBE_E2E_CLIENT_SECRET environment variable.

    .\scripts\run-e2e.ps1 -Kubernetes -Gateway -Integration

Broker outage and recovery verification:

    .\scripts\test-kubernetes-outbox-recovery.ps1

The recovery test temporarily stops RabbitMQ.
Run it only in an isolated development or test environment.

See [Kubernetes Deployment](docs/kubernetes-deployment.md).

Avoid running the complete Docker Compose and Kubernetes
environments simultaneously on memory-constrained machines.

### Option 3: Microsoft Azure

CareBridge includes modular Bicep infrastructure templates
and PowerShell deployment preparation for Microsoft Azure.

The architecture is designed around:

- Azure Container Apps.
- Azure Container Registry.
- Azure Database for PostgreSQL Flexible Server.
- Azure Key Vault.
- Managed identities.
- Virtual network integration.
- Private PostgreSQL connectivity.
- RabbitMQ persistent NFS storage.
- Azure Monitor and Log Analytics.
- External HTTPS ingress and internal backend ingress.

Bicep compilation, deployment preparation, local image builds,
database bootstrap and infrastructure CI have been verified.

Live Azure provisioning and deployment have not been performed.

The current Azure templates cover the Java services and supporting
infrastructure, but do not include the C# Integration Service.

Azure deployment requires additional cloud verification,
explicit approval and cost assessment.

See [Azure Deployment Architecture](docs/azure-deployment.md).

## Application Screenshots

All healthcare information shown in these screenshots is fictional.

### Dashboard

Overview of patients, healthcare units and appointment statistics.

![CareBridge Dashboard](docs/screenshots/dashboard.png)

### Patient Management

Patient registry with search, filtering, pagination and management.

![Patient Management](docs/screenshots/patients.png)

### Appointment Management

Appointment scheduling, filtering and status management.

![Appointment Management](docs/screenshots/appointments.png)

### Appointment Calendar

Weekly appointment overview with date navigation,
healthcare unit filtering and appointment status filtering.

![Appointment Calendar](docs/screenshots/calendar.png)

### Healthcare Units

Healthcare unit directory and patient relationships.

![Healthcare Units](docs/screenshots/healthcare-units.png)

### Monitoring Dashboard

Historical Grafana screenshot from the verified Docker Compose environment, showing the three Java backend services.
The C# Integration Service has a separate monitoring dashboard.

![Grafana Monitoring](docs/screenshots/monitoring.png)

## Repository Structure

    CareBridge/
    |-- carebridge-api/
    |-- carebridge-notification-service/
    |-- carebridge-audit-service/
    |-- carebridge-integration-service/
    |-- carebridge-web/
    |-- contracts/
    |-- infrastructure/
    |   |-- azure/
    |   |-- kubernetes/
    |   |-- rabbitmq/
    |   |-- prometheus/
    |   |-- grafana/
    |-- scripts/
    |-- docs/
    |-- .github/workflows/
    |-- docker-compose.yml
    |-- docker-compose.full.yml
    |-- docker-compose.recovery-test.yml
    |-- docker-compose.release.yml
    |-- docker-compose.tracing.yml
    |-- .env.example
    |-- README.md

## Technical Documentation

### Architecture and Integration

| Document | Description |
| --- | --- |
| [System Architecture](docs/architecture.md) | Service boundaries, communication and architectural trade-offs |
| [RabbitMQ Integration](docs/rabbitmq-integration.md) | Messaging infrastructure and reliable event delivery |
| [Event Contracts](docs/event-contracts.md) | Versioned contracts and compatibility |
| [Integration Service](docs/integration-service.md) | C# architecture and event processing |
| [FHIR Integration](docs/fhir-integration.md) | Healthcare interoperability and resource validation |
| [API Gateway](docs/api-gateway.md) | Routing, rate limiting and gateway security |
| [OpenAPI](docs/openapi.md) | REST API documentation |

### Reliability, Security and Testing

| Document | Description |
| --- | --- |
| [Security Architecture](docs/security.md) | Authentication, authorization and container hardening |
| [DevSecOps](docs/devsecops.md) | Security scanning, SBOM and verification |
| [Resilience](docs/resilience.md) | Failure handling and recovery mechanisms |
| [Distributed Tracing](docs/distributed-tracing.md) | Cross-service tracing and log correlation |
| [Testing Strategy](docs/testing-strategy.md) | Automated verification approach |
| [Performance Testing](docs/performance-testing.md) | Controlled load and performance tests |

### Infrastructure and Delivery

| Document | Description |
| --- | --- |
| [Docker Environment](docs/docker-environment.md) | Complete local environment |
| [Kubernetes Deployment](docs/kubernetes-deployment.md) | Orchestration, persistence and recovery |
| [Azure Deployment](docs/azure-deployment.md) | Cloud infrastructure preparation and limitations |
| [Continuous Delivery](docs/continuous-delivery.md) | Automated container publication |

## Scope and Limitations

CareBridge is a software engineering portfolio project,
not a production healthcare platform.

The following limitations remain:

- Only fictional healthcare data is supported for demonstration.
- Notifications are simulated; no real emails or SMS are sent.
- No connection to an external healthcare information system.
- Restricted read-only FHIR R4 support, not full FHIR conformance.
- At-least-once message delivery, not exactly-once delivery.
- No guarantee of lossless dead-letter transfer under every failure.
- Local HTTP communication and development-mode Keycloak.
- Local single-node Kubernetes verification.
- No infrastructure-level high availability.
- Kubernetes NetworkPolicies are not applied locally; enforcement remains unverified.
- Complete fresh Kubernetes installation remains unverified.
- Read-only container root filesystems are not enforced.
- Java application containers retain GID 0.
- Live Azure deployment has not been performed.
- Azure templates do not include the C# Integration Service.
- No completed healthcare regulatory compliance assessment.
- No verified production scalability or availability guarantees.

Automated tests and controlled failure scenarios demonstrate
specific system behavior within the tested environments.
They do not guarantee reliability or security under every
possible production condition.

## Engineering Skills Demonstrated

CareBridge demonstrates practical experience across the
software development lifecycle.

| Competency | Practical application |
| --- | --- |
| Software architecture | Service decomposition and independent data ownership |
| Java development | Quarkus REST APIs, persistence and asynchronous processing |
| C# development | ASP.NET Core, Clean Architecture and EF Core |
| System integration | RabbitMQ, event contracts and FHIR interoperability |
| Database engineering | Relational modeling, migrations, constraints and concurrency |
| Distributed systems | Eventual consistency, retries and idempotent processing |
| Application security | OIDC, JWT validation and resource-level authorization |
| Quality assurance | Automated regression, integration and end-to-end testing |
| Troubleshooting | Structured logs, distributed traces and controlled failure analysis |
| DevOps | Container builds, orchestration and automated delivery |
| DevSecOps | Security gates, vulnerability scanning and dependency inventories |
| Cloud engineering | Azure infrastructure-as-code and deployment preparation |
| Technical documentation | Architecture decisions, verification evidence and limitations |

## Project Purpose

CareBridge was developed to explore how modern software systems
can combine reliable backend development, healthcare interoperability,
distributed communication, application security and automated delivery.

The project emphasizes not only implementing functionality,
but also verifying system behavior during failures, documenting
architectural trade-offs and maintaining reproducible engineering
evidence.
