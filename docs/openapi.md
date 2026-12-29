# OpenAPI and Swagger UI

CareBridge provides OpenAPI contracts for the Core API and Audit Service
using Quarkus SmallRye OpenAPI.

## API coverage

- Core API: 26 operations.
- Audit Service: 7 operations.
- Unique operation identifiers, summaries and resource tags.
- Explicit response documentation for selected operations.
- JWT Bearer authentication using Keycloak access tokens.

## Security

Protected operations document the bearerAuth security scheme.

The public /hello and /fhir/metadata operations do not require authentication.
An OpenAPI filter ensures their documentation reflects the actual access rules.

OpenAPI and Swagger UI are disabled in the production profile.
This has been verified against packaged Docker containers.

## Development and testing

- OpenAPI: /q/openapi
- Swagger UI: /q/swagger-ui/

When the management interface is enabled, documentation may be served
through the configured management interface.

## Contract exports

Maven packaging generates:

- target/openapi/openapi.json
- target/openapi/openapi.yaml

GitHub Actions publishes the generated contracts as build artifacts.

## Verification

Automated tests cover contract availability, operation identifiers,
operation summaries, JWT security documentation and Swagger UI availability.

The generated contracts have also been validated locally using Redocly CLI.

## Limitations

Some documentation lint warnings remain.
Not every response has a detailed schema.
FHIR support remains a restricted read-only R4 integration, including search and paginated Bundles.
OpenAPI documentation does not replace runtime authorization.

## Advanced FHIR contracts

The FHIR OpenAPI contract covers seven endpoints,
including the public CapabilityStatement, three resource
read endpoints and three resource search endpoints.

Automated contract tests verify operation identifiers,
FHIR response media types and supported search parameters.

The OpenAPI response schemas do not describe every
FHIR resource element or profile constraint.

See [FHIR integration](fhir-integration.md).
