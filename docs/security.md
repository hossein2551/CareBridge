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

Tokens issued for another service are rejected unless
they explicitly contain the required audience.

The web and E2E clients receive both required audiences
through Keycloak protocol mappers.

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

## Limitations

The current environment is intended for development,
integration testing and portfolio demonstration.

Production deployment requires additional controls,
including TLS, dedicated broker credentials, secret
management and infrastructure security hardening.

Only synthetic healthcare data is supported.
