# API Gateway

CareBridge uses NGINX as a reverse proxy and API Gateway,
integrated into the frontend container.

## Architecture

Browser / API client
    |
    v
NGINX Gateway (localhost:5174)
    |
    +-- Core API (api:8080)
    +-- Audit Service (audit:8082)

The Notification Service is not exposed through the gateway.
Keycloak remains available separately on port 8280.

## Routing

| Route | Destination |
|---|---|
| /api/patients | Core API |
| /api/appointments | Core API |
| /api/healthcare-units | Core API |
| /api/audit/events | Audit Service |
| /api/admin/dead-letters | Audit Service |
| /fhir/Patient | Core API |
| /fhir/Organization | Core API |
| /fhir/Appointment | Core API |
| /fhir/metadata | Core API |
| /gateway/health | NGINX |

Unknown API routes and management endpoints return HTTP 404.

## Security and reliability

- JWT authorization headers are forwarded to backend services.
- Authentication and role-based authorization remain enforced
  by the backend services.
- Rate limiting: 20 requests per second per observed client IP.
- Burst allowance: 40 additional requests.
- Excess traffic receives HTTP 429.
- Maximum request body size: 1 MB.
- Connection timeout: 5 seconds.
- Read and send timeouts: 30 seconds.
- Automatic upstream request retries are disabled.
- Docker DNS supports backend address resolution.
- Gateway-generated request IDs are forwarded to backend services.
- Security headers include nosniff, DENY and no-referrer.
- Structured access logs exclude URLs, query strings,
  authorization headers and request bodies.

## Frontend integration

The containerized Vue frontend uses relative API URLs.
Browser API requests therefore pass through the same-origin
NGINX Gateway.

Standalone frontend development remains supported.

## Automated verification

Run from the repository root:

    ./scripts/test-gateway-security.ps1
    ./scripts/setup-e2e-auth.ps1
    ./scripts/run-e2e.ps1 -Gateway
    ./scripts/test-gateway-rate-limit.ps1

The authenticated E2E test verifies patient and appointment
operations, RabbitMQ event delivery, notification persistence,
audit persistence and FHIR interoperability.

GitHub Actions runs both direct backend and gateway E2E tests.
The gateway is distributed through the existing frontend image.

## Limitations

- Direct backend ports remain bound to localhost for diagnostics.
- The gateway is not an exclusive network security boundary.
- Rate limits are local configuration values, not production
  capacity recommendations.
- Clients behind NAT may share the same rate limit.
- Gateway health verifies NGINX availability, not upstream health.
- TLS termination and production ingress are not configured.
- Request IDs do not yet provide distributed tracing.
- NGINX error logs may contain request URLs.
- The rate limiting test is not a full performance benchmark.

## Integration Service routing

The gateway routes /api/integrations requests to the
C# Integration Service using the existing rate limiting
and request correlation configuration.

Integration REST endpoints require an authenticated
ADMIN identity.

Management endpoints are not exposed through the gateway.

Authenticated integration requests and anonymous access
rejection were verified using the published release images.

See [Integration Service](integration-service.md).
