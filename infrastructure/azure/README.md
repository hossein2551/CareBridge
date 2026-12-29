# CareBridge Azure Architecture

## Target environment

- Region: Sweden Central
- Subscription: Azure for Students
- Deployment model: Azure Container Apps Consumption
- Infrastructure as Code: Bicep
- Dedicated resource group: carebridge-dev-rg

## Application services

| Service | vCPU | Memory |
|---|---:|---:|
| API | 0.25 | 0.5 GiB |
| Notification | 0.25 | 0.5 GiB |
| Audit | 0.25 | 0.5 GiB |
| Web Gateway | 0.25 | 0.5 GiB |
| RabbitMQ | 0.5 | 1 GiB |
| Keycloak | 0.5 | 1 GiB |

## Infrastructure

- Azure Container Registry Basic.
- PostgreSQL Flexible Server Standard_B1ms.
- Separate databases and application database roles.
- Dedicated Keycloak database.
- Persistent RabbitMQ storage.
- Azure Key Vault and managed identities.
- Azure Monitor and Log Analytics.
- HTTPS ingress and internal service communication.
- GitHub Actions deployment automation.

## Cost management

- Temporary development and demonstration environment.
- No production availability guarantees.
- Resource sizing subject to runtime verification.
- Minimize log ingestion and retention costs.
- No real patient data.
- No billable deployment without explicit approval.
- Existing Azure projects must remain unaffected.
- Student credit balance remains unverified.
- Subscription quotas and storage costs remain unverified.
- Remove temporary resources after verification when approved.
