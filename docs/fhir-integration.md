# HL7 FHIR R4 Integration

## Overview

CareBridge provides a limited, read-only HL7 FHIR R4
(4.0.1) interface for healthcare interoperability.

The implementation uses typed HAPI FHIR 9.0.1 resource models,
local experimental profiles, resource validation, database-backed
search, paginated search Bundles and distributed Java-to-C#
FHIR transformation.

FHIR reads reuse existing domain services and databases
without introducing a separate FHIR persistence layer.

## Supported endpoints

| Method | Endpoint | Access |
| --- | --- | --- |
| GET | /fhir/metadata | Public |
| GET | /fhir/Patient/{id} | ADMIN, DOCTOR, NURSE |
| GET | /fhir/Patient | ADMIN, DOCTOR, NURSE |
| GET | /fhir/Organization/{id} | ADMIN, DOCTOR, NURSE |
| GET | /fhir/Organization | ADMIN, DOCTOR, NURSE |
| GET | /fhir/Appointment/{id} | ADMIN, DOCTOR, NURSE |
| GET | /fhir/Appointment | ADMIN, DOCTOR, NURSE |

Resources are returned as application/fhir+json.

The CapabilityStatement advertises supported resource types,
read and search interactions, and local resource profiles.

The API also exposes FHIR endpoint contracts through its
development OpenAPI documentation.

## Search

Search is performed against the existing PostgreSQL database.
Authorization restrictions are applied before pagination
and total-count calculation.

| Resource | Supported search parameters |
| --- | --- |
| Patient | _id, name, family, given, birthdate, organization |
| Organization | _id, name, identifier, address-city |
| Appointment | _id, patient, status, date |
| All resources | _count, _offset |

Name and city searches use case-insensitive prefix matching.
SQL wildcard characters are escaped and query parameters
are bound rather than concatenated into SQL statements.

Patient birthdate searches support year precision.

Organization identifier searches support identifier values,
not system-qualified token expressions.

Reference searches accept positive numeric identifiers
or supported relative resource references.

Appointment date searches accept YYYY-MM-DD and use
Europe/Stockholm calendar-day boundaries.

Unsupported, repeated, empty or malformed search parameters
are rejected rather than silently ignored.

Search supports a deliberately restricted subset of
FHIR R4 search semantics.

## Pagination and search Bundles

Search results are returned as FHIR Bundle resources
with type searchset.

Bundles contain:

- Total number of authorized matching resources
- Resource entries with fullUrl identifiers
- Self and first navigation links
- Previous and next links when applicable
- Original search parameters preserved in navigation links

The default page size is 20 and the maximum is 100.
The maximum supported offset is 1000000.

Results use deterministic ordering.

FHIR_BASE_URL configures the trusted absolute base URL
used for resource and pagination links. The default local
gateway URL is http://localhost:5174/fhir.

Client-supplied Host headers are not used to construct
the canonical search links.

Offset pagination does not provide a stable snapshot
when underlying records change between requests.

## Resource mapping

### Patient

- Resource identifier
- Given name and family name
- Birth year using FHIR partial date precision
- Managing organization reference when available
- CareBridge Patient profile declaration

### Organization

- Resource identifier
- Organization name
- Organization code represented as an identifier
- City represented through the address element
- CareBridge Organization profile declaration

### Appointment

- Resource identifier
- Patient participant reference
- Healthcare organization supportingInformation reference
- Start and end timestamps converted to UTC
- Appointment status
- CareBridge Appointment profile declaration

| CareBridge status | FHIR R4 status |
| --- | --- |
| SCHEDULED | booked |
| COMPLETED | fulfilled |
| CANCELLED | cancelled |

Participant acceptance information is not tracked.
Participant status is represented as needs-action.

## Appointment scheduling

Appointments support explicit start and end times.

The supported scheduling time zone is Europe/Stockholm.
Invalid and ambiguous local timestamps during daylight-saving
transitions are rejected.

Database migrations V8 and V9 introduce appointment
time details and database-level overlap protection.

PostgreSQL exclusion constraints prevent overlapping
scheduled appointments within the same healthcare unit.

Pessimistic locking serializes concurrent booking
operations for the same healthcare unit.

Adjacent appointments are allowed, and cancelled
appointments no longer block the corresponding interval.

Legacy appointments without complete time information
return HTTP 422 when requested individually through FHIR
and are excluded from FHIR appointment search results.

## CareBridge FHIR R4 profiles

CareBridge provides three experimental StructureDefinition profiles.

| Profile | Required information |
| --- | --- |
| CareBridgePatient | ID, family name, given name and birth year |
| CareBridgeOrganization | ID, name, identifier and city |
| CareBridgeAppointment | ID, status, start, end, participant actor, participant status and supporting information |

The profiles are stored in:

carebridge-api/src/main/resources/fhir/profiles

Their canonical URLs are:

- https://carebridge.example/fhir/StructureDefinition/carebridge-patient
- https://carebridge.example/fhir/StructureDefinition/carebridge-organization
- https://carebridge.example/fhir/StructureDefinition/carebridge-appointment

The local profile version is 1.0.0.

HAPI FHIR loads the definitions through a validation support
chain that includes local profile definitions, standard R4
definitions, terminology support and snapshot generation.

Mapped resources declare their profile through meta.profile.
The CapabilityStatement advertises the supported profiles.

The profiles use reserved example-domain canonical URLs.
They are not externally published or certified healthcare
interoperability standards.

## Validation and OperationOutcome

FHIR validation uses HAPI FHIR instance validation.

Positive, negative and mapper integration tests verify
resource structure and local profile requirements.

FHIR REST error responses use typed OperationOutcome
resources with generic diagnostics rather than exposing
internal exception details.

Automatic validation of every HTTP response is not enabled.

Authentication failures generated before REST processing
and errors generated directly by the gateway are not
guaranteed to use the OperationOutcome format.

A public FHIR validation operation is not provided.

## Security and privacy

The FHIR interface uses Keycloak OIDC authentication,
JWT audience validation and role-based authorization.

ADMIN users can access resources across healthcare units.
DOCTOR and NURSE users can only read resources within
their assigned healthcare units.

Search results and total counts respect these restrictions.

Real JWT security tests verify administrator access,
anonymous and malformed-token rejection, and healthcare
unit isolation for doctors and nurses.

FHIR REST responses use Cache-Control: no-store and
Referrer-Policy: no-referrer.

The Nginx gateway restricts exposed routes and applies
request rate limiting.

Gateway access logs exclude request URLs and query strings.
FHIR location-level Nginx error logging is disabled to
reduce accidental disclosure of sensitive search parameters.

OpenTelemetry span processing and export filtering remove
selected URL-related attributes before trace export.

The privacy controls were tested using synthetic search
markers in Jaeger traces and gateway logs.

These controls do not guarantee removal of sensitive data
from every possible log, span name, event, link, status
message or infrastructure component.

Disabling FHIR location-level error logs also reduces
available gateway troubleshooting information.

## Distributed Java and C# integration

Appointment creation publishes AppointmentCreated events
through the transactional outbox and RabbitMQ.

Notification, audit and C# integration services maintain
independent databases and idempotent event processing.

The existing version 1 event contract supports three
additional optional fields:

- patientId
- appointmentStartUtc
- appointmentEndUtc

The three fields must either all be present or all be absent.

Extended events allow the C# integration service to transform
appointment information into a FHIR R4 Appointment resource.

The transformation includes resource identifiers, the local
FHIR profile, UTC timestamps, patient references,
organization references and booked status.

Legacy events remain supported and retain their original
simulated integration-envelope representation.

The C# integration service stores transformed resources
in its independent database.

The shared cross-language transformation fixture is:

contracts/fhir/appointment-transformation-v1.json

Java and C# tests compare their transformation output
against the shared expected FHIR representation.

Java additionally validates the fixture and mapped
resource using HAPI FHIR.

The distributed E2E workflow compares relevant FHIR fields
from the Java API and the C# integration database.

The E2E comparison is field-based rather than a complete
JSON equivalence comparison.

## Verification

The implementation has been verified through:

- Typed resource mapping and serialization tests
- HAPI FHIR resource and profile validation tests
- REST read and search endpoint tests
- Database-backed search and pagination tests
- Healthcare unit authorization tests
- Real Keycloak JWT security tests
- OperationOutcome and response privacy tests
- OpenAPI contract tests
- Appointment persistence and concurrency tests
- Daylight-saving time and overlap validation
- Java producer and consumer event contract tests
- C# FHIR parsing and transformation tests
- Shared Java and C# transformation contract tests
- Authenticated Docker-based end-to-end tests
- Distributed event delivery and broker recovery tests
- Distributed tracing and privacy verification

The verified phase 26 CI backend results are:

| Service | Tests | Failures | Errors | Skipped |
| --- | ---: | ---: | ---: | ---: |
| Java API | 426 | 0 | 0 | 0 |
| Java Notification Service | 262 | 0 | 0 | 0 |
| Java Audit Service | 335 | 0 | 0 | 0 |
| C# Integration Service | 139 | 0 | 0 | 0 |
| Total | 1162 | 0 | 0 | 0 |

These totals cover the complete backend regression suites,
not exclusively FHIR tests.

The C# suite includes 25 FHIR-specific test cases.

All nine CI/CD workflows completed successfully and all
five application container images were published.

The delivery vulnerability reports contained no reported
HIGH or CRITICAL findings under the configured scan policy.

Six CycloneDX SBOM files contained 1548 component entries
in total. This is not a count of unique dependencies.

Verification evidence:

- Backend CI run: 52169161069
- Integration CI run: 52169161168
- Authenticated E2E CI run: 52169161056
- Continuous Delivery run: 52169161034

Security scanning represents a point-in-time assessment
and does not establish that the platform is vulnerability-free.

## Limitations

CareBridge is not a complete or certified FHIR server.

The implementation does not provide:

- FHIR create, update, patch or delete operations
- Transaction or batch Bundles
- Subscriptions or bulk data export
- Comprehensive FHIR search semantics
- Search chaining, includes or reverse includes
- A public StructureDefinition endpoint
- A public FHIR validation operation
- Comprehensive external terminology services
- National healthcare profile certification
- Integration with a real electronic health record system

The local profiles are experimental.

The supported resource fields and scheduling rules reflect
the simplified CareBridge domain model.

The C# transformation covers appointment creation events,
not a complete bidirectional FHIR synchronization workflow.

The advanced FHIR implementation has been verified in
local Docker and CI environments. Live Azure deployment
and advanced FHIR verification on Kubernetes remain
outside the completed verification scope.

Only synthetic patient data is used. The platform is
not intended for production clinical use.
