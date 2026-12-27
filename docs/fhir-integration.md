# HL7 FHIR R4 Integration

## Overview

CareBridge provides a limited, read-only HL7 FHIR R4
(4.0.1) interface for healthcare interoperability.

The interface maps existing domain data to FHIR resources
without introducing a separate persistence layer.

## Supported endpoints

| Method | Endpoint | Access |
| --- | --- | --- |
| GET | /fhir/metadata | Public |
| GET | /fhir/Patient/{id} | ADMIN, DOCTOR, NURSE |
| GET | /fhir/Organization/{id} | ADMIN, DOCTOR, NURSE |
| GET | /fhir/Appointment/{id} | ADMIN, DOCTOR, NURSE |

Resources are returned as application/fhir+json.

## Security

The FHIR interface uses the existing Keycloak OIDC
authentication and role-based authorization.

Patient and appointment access reuse existing domain
services and healthcare unit access restrictions.
Organization access is explicitly restricted by
healthcare unit authorization.

## Resource mapping

### Patient

- Resource identifier
- Given name and family name
- Birth year using FHIR partial date precision
- Managing organization reference when available

### Organization

- Resource identifier
- Organization name
- Organization code
- City

### Appointment

- Resource identifier
- Patient reference
- Healthcare organization reference
- Start and end timestamps converted to UTC
- Appointment status

Status mapping:

| CareBridge | FHIR R4 |
| --- | --- |
| SCHEDULED | booked |
| COMPLETED | fulfilled |
| CANCELLED | cancelled |

## Appointment scheduling

Appointments support explicit start and end times.

The default scheduling time zone is Europe/Stockholm.
The application rejects invalid or ambiguous local
timestamps during daylight-saving transitions.

Database migrations V8 and V9 introduce appointment
time details and database-level overlap protection.

PostgreSQL exclusion constraints prevent overlapping
scheduled appointments within the same healthcare unit.

Pessimistic locking serializes concurrent booking
operations for the same healthcare unit.

Adjacent appointments are allowed, and cancelled
appointments no longer block the corresponding interval.

## Distributed integration

FHIR reads use the existing API database and do not
replace the asynchronous integration architecture.

Appointment creation continues to publish events
through the transactional outbox and RabbitMQ.

Notification and audit services retain independent
databases and idempotent event processing.

## Verification

The implementation has been verified through:

- Resource mapping tests
- REST endpoint tests
- Authentication and authorization tests
- Appointment persistence tests
- Daylight-saving time validation
- Overlapping appointment rejection
- Concurrent booking tests
- Authenticated Docker-based end-to-end tests
- Distributed event delivery verification

The local API regression suite completed with:

- 182 tests
- 0 failures
- 0 errors
- 0 skipped tests

The authenticated E2E script verifies all three FHIR
resources, UTC conversion, CapabilityStatement,
anonymous access rejection and distributed event delivery.

## Limitations

CareBridge is not a complete or certified FHIR server.

The current implementation does not support FHIR search,
write operations, subscriptions, transactions, bundles,
terminology services or comprehensive profile validation.

FHIR-specific OperationOutcome error responses are not
implemented comprehensively.

Legacy appointments without complete time information
cannot be exported as FHIR Appointment resources and
return HTTP 422.

The scheduling time zone must remain consistent with
existing appointment data.

Participant acceptance information is not tracked.
FHIR participant status is represented as needs-action.

Concurrency tests verify database-backed booking
protection in a controlled single-instance environment.

Only synthetic patient data is used. The platform is
not intended for production clinical use.

## CareBridge FHIR R4 profiles

CareBridge provides three experimental StructureDefinition profiles:

| Profile | Required information |
| --- | --- |
| CareBridgePatient | ID, family name, given name and birth year |
| CareBridgeOrganization | ID, name, identifier and city |
| CareBridgeAppointment | ID, status, start, end, participant and supporting information |

The profiles are stored in carebridge-api/src/main/resources/fhir/profiles.

HAPI FHIR loads the local definitions and supports snapshot generation
and profile-specific validation.

Mapped resources declare their profile through meta.profile.
The CapabilityStatement also advertises the supported profiles.

The profiles use reserved carebridge.example canonical URLs.
They are local experimental profiles, not externally published
or certified healthcare interoperability standards.

Validation is verified through positive, negative and mapper
integration tests. Automatic validation of every HTTP response
is not currently enabled.
