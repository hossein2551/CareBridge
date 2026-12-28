# Security Architecture

## Authentication and authorization

CareBridge uses Keycloak and OpenID Connect (OIDC)
to authenticate requests using JWT access tokens.

The platform applies role-based access control (RBAC)
with ADMIN, DOCTOR and NURSE roles.

Patient and appointment access is restricted according
to healthcare unit assignments.

## JWT audience validation

Each protected backend validates its intended audience:

- CareBridge API: carebridge-api
- Audit Service: carebridge-audit-service
- C# Integration Service: carebridge-integration-service

Tokens issued for another service are rejected unless
they explicitly contain the required audience.

The web and E2E clients receive the required service audiences
through Keycloak protocol mappers.

## C# Integration Service security

The Integration Service validates JWT issuer, audience,
token lifetime and signing key using Keycloak.

Protected integration endpoints require the
IntegrationAdmin authorization policy.

The service exposes application traffic on port 8083
and a separate metrics management port on 9103.

When the management port is configured, non-metrics
requests on that port are rejected. Metrics requests
on the application port are also rejected.

Authenticated integration API access and rejection
of anonymous requests were verified through the
Kubernetes gateway E2E tests.

Local development uses HTTP for Keycloak metadata.
Production deployment requires HTTPS and verified
network isolation for the management endpoint.

## Default-deny authorization

Unannotated REST endpoints are denied by default.

Public endpoints must explicitly permit anonymous access.
Examples include the FHIR CapabilityStatement and
the greeting endpoint.

## Automated security verification

The authenticated E2E pipeline executes
scripts/test-jwt-security.ps1 using a real Keycloak instance.

The tests verify:

- Missing required audiences are rejected.
- Audit-only tokens cannot access the CareBridge API.
- Correct audiences are accepted.
- Anonymous requests to protected endpoints are rejected.
- Malformed JWTs are rejected.
- Explicit public endpoints remain accessible.
- Temporary security test clients are removed.

## Regression verification

The security hardening regression run passed:

| Service | Tests |
| --- | ---: |
| CareBridge API | 190 |
| Notification Service | 168 |
| Audit Service | 238 |
| Total | 596 |

Failures: 0. Errors: 0. Skipped: 0.

These counts exclude separate Failsafe integration tests.

## Container runtime security

All five application services run as non-root users in
the verified local Kubernetes environment.

| Service | UID | GID |
|---|---:|---:|
| Java API | 185 | 0 |
| Notification Service | 185 | 0 |
| Audit Service | 185 | 0 |
| C# Integration Service | 1654 | 1654 |
| Nginx Web Gateway | 101 | 101 |

The Kubernetes application containers enforce:

- runAsNonRoot enabled.
- Privilege escalation disabled.
- All Linux capabilities dropped.
- RuntimeDefault Seccomp profile.

Runtime inspection of /proc/1/status confirmed zero
permitted, effective and bounding capabilities,
NoNewPrivs set to 1 and Seccomp set to 2 for all
five application services.

The Nginx gateway listens internally on port 8080,
allowing it to operate without privileged port access.
External Kubernetes service access remains on port 80.

The standard Docker image and Azure-specific web image
were also tested locally with non-root execution,
dropped capabilities and privilege escalation disabled.

## Runtime security verification

Verified release:
`ac4aa1690356cbf166c88899caf916cd879c364c`.

- All five published GHCR images were deployed successfully.
- All five application services passed runtime security checks.
- Authenticated Kubernetes gateway E2E tests passed.
- Java and C# distributed event delivery passed.
- FHIR R4 interoperability tests passed.

## Container security limitations

- Java application processes retain primary group GID 0.
- Read-only root filesystems are not enforced.
- Infrastructure containers are outside this application
  runtime verification scope.
- NetworkPolicy enforcement remains unverified.
- Azure container testing was local, not a live cloud deployment.
- These controls do not establish production security compliance.

## Limitations

The current environment is intended for development,
integration testing and portfolio demonstration.

Production deployment requires additional controls,
including TLS, dedicated broker credentials, secret
management and infrastructure security hardening.

Only synthetic healthcare data is supported.
