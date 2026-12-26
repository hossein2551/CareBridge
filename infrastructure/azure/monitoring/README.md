# Azure Monitor and Log Analytics

## Architecture

CareBridge uses a centralized Log Analytics workspace
for Azure Container Apps console and system logs.

The planned monitoring environment covers:

- API
- Notification Service
- Audit Service
- RabbitMQ
- Keycloak
- Web Gateway

## Cost controls

- Log Analytics pricing tier: PerGB2018.
- Retention: 30 days.
- Configured daily ingestion cap: 0.1 GB.
- No paid alert rules are provisioned.
- The daily cap is not a guaranteed spending limit.

## Monitoring queries

| Query | Purpose |
|---|---|
| application-logs | Recent application logs |
| application-errors | Potential errors and exceptions |
| system-events | Container platform events |
| log-volume | Log ingestion trends |
| error-trends | Error trends over time |

## Usage

Preview available queries without Azure requests:

    .\scripts\query-azure-monitor.ps1

Execute all queries after deployment:

    .\scripts\query-azure-monitor.ps1 -Apply

Execute a specific query:

    .\scripts\query-azure-monitor.ps1 -Query application-errors -Apply

## Security

Access to monitoring data must be controlled through Azure RBAC.
Passwords, access tokens and patient payloads must not be logged.

## Verification status

The monitoring infrastructure and query scripts are prepared locally.

Live verification remains required for:

- Diagnostic log ingestion.
- KQL table and column compatibility.
- Logs from all six applications.
- Error detection during controlled failures.
- Actual ingestion costs and retention.
- Sensitive data exclusion.

The existing Prometheus, Grafana and Jaeger environments
remain available for local monitoring and distributed tracing.

Azure Monitor does not currently replace the existing
distributed tracing environment.

No live Azure monitoring deployment has been performed.
