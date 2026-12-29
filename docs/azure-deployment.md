# Azure Deployment Architecture

## Overview

CareBridge includes infrastructure-as-code and deployment preparation
for Microsoft Azure in the Sweden Central region.

The Azure environment is designed for temporary demonstrations and
integration testing, not production healthcare workloads.

## Architecture

- Azure Container Apps with a Consumption workload profile.
- Azure Container Registry for seven container images.
- Azure Database for PostgreSQL Flexible Server.
- Four logical databases with separate application database roles.
- RabbitMQ with persistent NFS storage.
- Keycloak with PostgreSQL persistence.
- Azure Key Vault for application secrets.
- Seven separate managed identities.
- Virtual network integration and private PostgreSQL connectivity.
- Azure Monitor and Log Analytics.
- HTTPS gateway for external application access.

## Infrastructure as Code

The infrastructure is defined using modular Bicep templates under
infrastructure/azure.

Deployment is divided into three phases:

1. Infrastructure provisioning.
2. Database bootstrap.
3. Application deployment.

This separation allows infrastructure, database initialization and
application startup to be verified independently.

## Security

The design includes:

- Separate managed identities for each workload.
- Registry-scoped AcrPull permissions.
- Secret-scoped Key Vault permissions.
- TLS certificate verification for PostgreSQL connections.
- Internal ingress for backend services.
- External HTTPS ingress for the web gateway and Keycloak.
- Optional Key Vault network restrictions.
- Disabled PostgreSQL public network access.
- Disabled Azure Container Registry administrator access.
- Synthetic patient data only.

The NFS storage configuration is intended for demonstration use.
Its transport security and root permissions require further review
before any production deployment.

## Deployment Scripts

| Script | Purpose |
| --- | --- |
| deploy-azure.ps1 | Deployment planning and safety checks |
| publish-azure-images.ps1 | Build, scan and optionally publish images |
| initialize-azure-secrets.ps1 | Initialize Key Vault secrets |
| run-azure-db-bootstrap.ps1 | Execute and verify database bootstrap |
| configure-azure-keycloak.ps1 | Configure frontend authentication |
| test-azure-readiness.ps1 | Verify application readiness |
| setup-azure-e2e-auth.ps1 | Configure the integration test account |
| test-azure-e2e.ps1 | Execute authenticated smoke tests |
| query-azure-monitor.ps1 | Query application and platform logs |

## Verified Preparation

- Local Bicep compilation.
- Deployment parameter compilation.
- PowerShell syntax validation.
- Deployment dry-run validation.
- Local builds of seven Azure container images.
- Local container vulnerability scanning.
- Local PostgreSQL bootstrap and database isolation tests.
- Local RabbitMQ persistence tests.
- Azure infrastructure validation through GitHub Actions.
- Integration with the existing Continuous Delivery pipeline.

## Current deployment scope and security limitations

The Azure templates cover the Java API, Notification Service,
Audit Service, web gateway, RabbitMQ, Keycloak and database bootstrap.

The C# Integration Service is verified locally through Docker
and Kubernetes but is not included in the Azure deployment
templates or Azure gateway routing.

The Azure-specific Nginx image was locally verified with:

- Non-root execution using UID and GID 101.
- All Linux capabilities dropped.
- Privilege escalation disabled.
- Internal HTTP port 8080.
- Successful gateway health verification.

Azure Container Apps target ports and gateway health probes
are configured for port 8080.

The NFS storage account uses default-deny network ACLs
with access permitted from the Container Apps subnet.

HTTPS-only storage access is disabled and the NFS share
uses NoRootSquash. RabbitMQ initialization changes ownership
of the mounted data directory when starting as root before
switching to the rabbitmq user.

NFS transport encryption, root permissions and effective
network isolation require further cloud verification.

Production security and live Azure operation are not verified.

## Remaining Cloud Verification

The following activities have not been completed in Azure:

- Actual infrastructure provisioning.
- Azure Container Registry image publication.
- Managed identity and Key Vault permission verification.
- PostgreSQL private connectivity and TLS verification.
- RabbitMQ NFS mounting and persistence verification.
- Keycloak startup and authentication.
- Application deployment and gateway routing.
- Authenticated smoke tests.
- Distributed event delivery and recovery tests.
- Azure Monitor ingestion and query verification.
- Resource cleanup and actual cost verification.

The deployment orchestration script remains intentionally blocked
from performing live deployments.

PostgreSQL 17 is currently selected for Azure, while the local
environment uses PostgreSQL 18. Compatibility must be verified.

## Cost Control

Azure resources must not be provisioned without explicit approval
and verification of available student credits.

Estimated prices are preliminary and do not represent a guaranteed
spending limit.

## Deployment Status

Infrastructure preparation: completed.
Local validation: completed.
Automated infrastructure CI: completed.
Live Azure deployment: not performed.
Production readiness: not established.
