# Kubernetes Deployment

## Overview

CareBridge supports local Kubernetes deployment using Docker Desktop.

The environment includes:

- API, Notification Service, Audit Service, C# Integration Service and web gateway.
- Four independent PostgreSQL databases.
- RabbitMQ with persistent storage and automated bootstrap.
- Keycloak authentication with persistent storage.
- Services, ConfigMaps, Secrets and health probes.
- Optional CPU-based horizontal API scaling using Metrics Server and the local HPA manifest.

## Installation

Requirements:

- Docker Desktop with Kubernetes enabled.
- kubectl and PowerShell.
- A default StorageClass.
- Access to published CareBridge container images.

Run from the repository root:

    .\scripts\start-kubernetes.ps1

Existing credentials and persistent volumes are preserved during normal repeated installation when the original Secret remains available.
RabbitMQ bootstrap definitions are stored in a Kubernetes Secret.

## Access

Run in separate terminals:

    kubectl -n carebridge port-forward --address 127.0.0.1 service/web 5174:80
    kubectl -n carebridge port-forward --address 127.0.0.1 service/keycloak 8280:8080

Web: http://localhost:5174

Keycloak: http://localhost:8280

## Verification

Configure the carebridge-e2e service account with the ADMIN realm role.
Set KUBE_E2E_CLIENT_SECRET in the terminal running the tests.

    .\scripts\run-e2e.ps1 -Kubernetes
    .\scripts\test-kubernetes-outbox-recovery.ps1

The recovery test temporarily stops RabbitMQ.
Run it only in a dedicated development or test environment.

## Verified capabilities

| Capability | Result |
|---|---|
| Kubernetes manifest validation | Passed |
| Installation against existing cluster | Passed |
| Authenticated gateway communication | Passed |
| Distributed event delivery | Passed |
| FHIR R4 end-to-end verification | Passed |
| Horizontal API scaling | Passed |
| Rolling API update | Passed |
| Manual deployment rollback | Passed |
| Backend pod replacement | Passed |
| PostgreSQL persistence | Passed |
| RabbitMQ message persistence | Passed |
| Keycloak user and role persistence | Passed |
| RabbitMQ bootstrap from empty storage | Passed |
| Transactional Outbox recovery | Passed |
| Final functional regression | Passed |

## Recovery measurements

| Service | Pod replacement recovery |
|---|---:|
| API | 32.58 seconds |
| Notification | 32.50 seconds |
| Audit | 32.73 seconds |
| Mean | 32.60 seconds |

The rolling API update completed 62 successful requests
with no observed failed requests.

During a controlled RabbitMQ outage:

- API readiness remained UP.
- Consumer readiness changed to DOWN.
- All backend liveness checks remained UP.
- Appointment creation remained available.
- The outbox event remained PENDING.
- After recovery, the event became PUBLISHED.
- Both consumers persisted exactly one record with the same event UUID.

These are controlled local observations, not production guarantees.

## Limitations

- Single-node local Kubernetes cluster.
- No infrastructure-level high availability.
- Ingress is prepared but not operationally verified.
- NetworkPolicy enforcement was tested but was not effective in the local cluster. Policies are prepared but not applied.
- Metrics Server uses insecure kubelet TLS for local testing.
- Keycloak uses development mode and H2 storage.
- Kubernetes Secrets do not guarantee encryption at rest.
- Complete clean installation from empty persistent volumes
  has not been verified for all services.
- No external cloud deployment or production certification.

## C# integration extension

The local Kubernetes environment includes the C# Integration
Service Deployment, Service, ConfigMap and independent
PostgreSQL StatefulSet.

Authenticated event delivery, application replacement,
database persistence and broker recovery were verified.

The integration deployment was verified using both a locally
built image and a published GHCR image.
Installation on a fresh cluster remains unverified.

NetworkPolicies now include the integration service.
The policy manifest contains 30 rules, including default-deny,
DNS access and explicit ingress and egress rules for:

- Integration to PostgreSQL (TCP 5432).
- Integration to RabbitMQ (TCP 5672).
- Integration to Keycloak (TCP 8080).
- Web to Integration (TCP 8083).

The integration metrics port (9103) is not explicitly allowed
by these policies.

All policy manifests passed Kubernetes server-side dry-run
validation. They remain unapplied in the local cluster.
Runtime enforcement and complete network isolation require
verification in a NetworkPolicy-capable cluster.

See [Integration Service](integration-service.md).


## Verified hardened application release

Verified on December 28, 2026.

Release commit: `ac4aa1690356cbf166c88899caf916cd879c364c`.

All five application deployments reference published GHCR
images from the same verified release.

| Verification | Result |
|---|---|
| Server-side manifest validation | Passed |
| Sequential application rollouts | 5/5 passed |
| Non-root application execution | 5/5 passed |
| Dropped Linux capabilities | 5/5 passed |
| Privilege escalation prevention | 5/5 passed |
| Seccomp runtime filtering | 5/5 passed |
| Authenticated gateway E2E | Passed |
| Java and C# event delivery | Passed |
| FHIR R4 interoperability | Passed |

The four PostgreSQL StatefulSets use five-second health
probe timeouts to reduce unnecessary restarts under local
resource pressure.

The web container listens internally on port 8080.
The Kubernetes Service remains accessible on port 80,
and the local port-forward remains 5174:80.

These results were obtained in an existing single-node
Docker Desktop Kubernetes cluster. Fresh installation,
production scalability and NetworkPolicy enforcement
remain outside this verification scope.

See [Security Architecture](security.md) for runtime
security controls and remaining limitations.
