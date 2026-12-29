# Continuous Delivery

CareBridge uses GitHub Actions and GitHub Container Registry
(GHCR) for automated container delivery.

## Quality gates

Before publishing images, the delivery workflow requires
successful results for the same Git commit from:

- CareBridge Backend CI
- CareBridge Frontend CI
- Authenticated E2E CI

## Published images

- ghcr.io/hossein2551/carebridge-api
- ghcr.io/hossein2551/carebridge-notification-service
- ghcr.io/hossein2551/carebridge-audit-service
- ghcr.io/hossein2551/carebridge-web

Each image is tagged with sha-<full-commit-sha> and includes
OCI source and revision labels.

Authentication during publication uses GITHUB_TOKEN.

## Running a published version

Initialize the local environment using scripts/start-full.ps1.

Load the local FULL_* environment variables from
.env.full.local into the current PowerShell session.

Set CAREBRIDGE_IMAGE_TAG to a successfully published version.

Run:

    docker compose -p carebridge-full -f docker-compose.full.yml -f docker-compose.release.yml pull api notification audit web

    docker compose -p carebridge-full -f docker-compose.full.yml -f docker-compose.release.yml up -d --no-build api notification audit web

Existing database volumes are preserved.

## Verification

The published version was verified through:

- Successful backend, frontend and authenticated E2E CI.
- Successful publication of all four container images.
- Anonymous registry manifest access.
- Download and startup of published images.
- Authenticated end-to-end event processing.
- HL7 FHIR integration checks.
- Frontend HTTP availability.

## Limitations

This pipeline implements continuous delivery, not automatic
deployment to an external production environment.

The frontend image uses local development endpoint URLs.
Commit-based tags identify source revisions but are not
registry-enforced immutable tags.

The environment uses synthetic healthcare data and is not
intended for clinical production use.

## Cross-language release extension

The delivery pipeline now requires eight successful CI workflows
and publishes five versioned container images, including the
C# Integration Service.

The verified December 27, 2026 release passed all 985 backend
tests and authenticated direct and gateway E2E verification.

All five published images were pulled from GHCR and their OCI
source and revision labels were verified.

The release Compose configuration includes the integration
service and its independent PostgreSQL database.

Publication is performed per image and is not atomic across
the complete release.

See [Integration Service](integration-service.md).


## Advanced FHIR release

The subsequent phase 26 release passed 1162 backend tests
with zero failures, errors or skipped tests.

All eight CI workflows and Continuous Delivery succeeded.

Delivery run 52169161034 published all five application
images after the configured verification and security gates.

The authenticated E2E workflow includes real JWT-based
FHIR authorization tests and cross-language transformation
verification.

All five vulnerability reports contained zero reported
HIGH or CRITICAL findings.

Six CycloneDX SBOM reports contained 1548 component entries.

These results do not establish production readiness,
clinical certification or live Azure deployment.
