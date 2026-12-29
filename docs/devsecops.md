# DevSecOps and Software Supply Chain Security

## Overview

CareBridge integrates automated security controls into its continuous
integration and delivery pipeline.

## Security tools

| Tool | Purpose |
|---|---|
| Trivy | Container vulnerability scanning |
| CodeQL | Java, JavaScript and TypeScript security analysis |
| Gitleaks | Git history secret detection |
| Dependabot | Automated dependency update proposals |
| CycloneDX | Software Bill of Materials |

## Vulnerability remediation

The initial container scans reported 19 HIGH findings and no CRITICAL
findings.

Remediation included:

- Standardizing backend runtime images on Red Hat UBI 10 and Java 21.
- Updating Alpine runtime packages in the frontend image.
- Overriding the transitive Guava dependency to 33.7.2-jre.
- Rebuilding and rescanning all four container images.

| Service | Initial HIGH | Final HIGH | Final CRITICAL |
|---|---:|---:|---:|
| API | 8 | 0 | 0 |
| Notification | 1 | 0 | 0 |
| Audit | 1 | 0 | 0 |
| Web | 9 | 0 | 0 |
| Total | 19 | 0 | 0 |

No vulnerability exceptions were introduced.

## Continuous delivery security gates

The delivery workflow requires successful backend, frontend,
authenticated E2E, CodeQL and Gitleaks workflows for the same commit.

Open HIGH and CRITICAL CodeQL findings block delivery.

Each container image is scanned before publication to GHCR.
HIGH or CRITICAL container findings prevent that image from being
published.

Security reports and CycloneDX SBOMs are retained as GitHub Actions
artifacts for 30 days.

## Software Bill of Materials

Verified delivery run: 52169161034.

| Report | Component entries |
|---|---:|
| API image | 466 |
| Notification image | 370 |
| Audit image | 390 |
| Web runtime image | 72 |
| Frontend npm dependencies | 119 |
| C# Integration Service image | 131 |
| Total | 1548 |

The total includes components shared between services and does not
represent unique dependencies.

All five vulnerability reports and six SBOM reports were downloaded
and validated.

## Negative security testing

Gitleaks detected a synthetic credential in an isolated temporary
Git repository and returned the expected failure exit code.

Trivy detected the previously vulnerable Guava dependency in an
isolated test image and returned the expected failure exit code.

Neither test fixture was committed to CareBridge or published to GHCR.

## Dependency management

Dependabot is configured for Maven, npm, Docker and GitHub Actions.
Weekly update checks are configured without automatic merging.

The configuration becomes active when it reaches the default branch.

## Verification

- Six GitHub Actions workflows passed.
- Four container images passed HIGH and CRITICAL vulnerability scans.
- No open CodeQL alerts were reported during the explicit branch check.
- Local and CI Git history secret scans passed.
- Five CycloneDX SBOM reports were generated and verified.
- Both isolated negative scanner tests passed.

## Limitations

Security scanning cannot guarantee the absence of vulnerabilities.

Container scans enforce HIGH and CRITICAL severity thresholds.
Lower-severity findings are not covered by this delivery gate.

Container images are gated individually, not as an atomic release.

Negative scanner tests verify detection and failure behavior locally,
not the complete remote delivery rejection path.

Base image tags and security databases can change over time.
The results describe the verified builds and scanning conditions.

Dependabot activation remains pending until the configuration reaches
the default branch.

The npm SBOM inventories locked dependencies, not the exact contents
of the compiled frontend bundle.

CareBridge remains a portfolio and educational platform using
synthetic healthcare data, not a certified production healthcare system.
## Cross-language release security verification

Verified on December 27, 2026.

Release commit: `cfee7cb3fc04f524fbb8af5b614397a63423896b`.

| Container image | HIGH | CRITICAL | SBOM entries |
| --- | ---: | ---: | ---: |
| Java API | 0 | 0 | 399 |
| Notification Service | 0 | 0 | 370 |
| Audit Service | 0 | 0 | 390 |
| C# Integration Service | 0 | 0 | 131 |
| Web | 0 | 0 | 72 |

The separate frontend npm SBOM contains 119 component entries.

All six SBOM reports contain 1,481 entries in total.
Shared dependencies may appear in multiple reports.

The security pipeline includes:

- CodeQL analysis for Java, JavaScript/TypeScript and C#.
- Gitleaks secret scanning.
- Trivy container vulnerability scanning.
- NuGet dependency vulnerability checks.
- Dependabot configuration for Maven, npm, NuGet, Docker and GitHub Actions.
- CycloneDX software bills of materials.
- Eight successful CI workflows required before release publication.
- Five versioned GHCR container images.

Verification:
https://github.com/hossein2551/CareBridge/actions/runs/52100751491

Zero HIGH and CRITICAL findings describe the verified scan results,
not a guarantee that the application is free of vulnerabilities.
Dependabot automated updates depend on the default branch configuration.


## Advanced FHIR release security verification

The five vulnerability reports from delivery run
52169161034 contained zero reported CRITICAL, HIGH,
MEDIUM, LOW or UNKNOWN findings.

These results apply to the configured scanner scope,
policy and vulnerability database at the time of scanning.

All nine CI/CD workflows passed.

The advanced FHIR implementation also includes real JWT
authorization tests, healthcare unit isolation, restricted
gateway routing and selected URL-attribute trace filtering.

See [FHIR security and privacy](fhir-integration.md#security-and-privacy)
for the implemented controls and their limitations.

## Hardened application release verification

Verified on December 28, 2026.

Release commit: `ac4aa1690356cbf166c88899caf916cd879c364c`.

Continuous Delivery run: 52383253775.

- All nine CI/CD workflows passed.
- HIGH and CRITICAL CodeQL security gate passed.
- All five container images passed the Trivy security gate.
- Five container SBOMs and one frontend npm SBOM were generated.
- All five versioned images were published and verified in GHCR.
- All five published images were deployed to local Kubernetes.
- Non-root execution and runtime security controls were verified.
- Authenticated Kubernetes E2E tests passed.

Verification:
https://github.com/hossein2551/CareBridge/actions/runs/52383253775

A non-blocking Node.js 20 deprecation warning was reported
for actions/upload-artifact@v5.

These results apply to the verified release and configured
security gates, not a guarantee of zero vulnerabilities.
