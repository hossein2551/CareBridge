$ErrorActionPreference = "Stop"

$requiredVariables = @(
    "AUDIT_DB_USER",
    "AUDIT_DB_PASSWORD"
)

foreach ($name in $requiredVariables) {
    $value = [Environment]::GetEnvironmentVariable($name)

    if ([string]::IsNullOrWhiteSpace($value)) {
        throw "Missing environment variable: $name"
    }
}

if ($env:AUDIT_DB_USER -ne "carebridge_audit_user") {
    throw "Unexpected Audit database user"
}

$testUrl = "jdbc:postgresql://127.0.0.1:5432/carebridge_audit_test_db"

$backup = @{}

$overrides = @(
    Get-ChildItem Env: | Where-Object {
        $_.Name -like "QUARKUS_DATASOURCE_*"
    }
)

foreach ($variable in $overrides) {
    $backup[$variable.Name] = $variable.Value
}

Push-Location $PSScriptRoot

try {
    foreach ($name in $backup.Keys) {
        Remove-Item "Env:$name"
    }

    Write-Host "`n========== AUDIT TEST CONFIGURATION ==========" `
        -ForegroundColor Cyan

    Write-Host "Database: carebridge_audit_test_db"
    Write-Host "Database user: carebridge_audit_user"
    Write-Host "RabbitMQ host: 127.0.0.1"
    Write-Host "RabbitMQ port: 5673"
    Write-Host "Consumer enabled: false"
    Write-Host "Scheduler enabled: false"
    Write-Host "Parallel execution: false"

    mvn clean test `
        "-Dquarkus.datasource.jdbc.url=$testUrl" `
        "-Dquarkus.datasource.username=carebridge_audit_user" `
        "-Dcarebridge.rabbitmq.host=127.0.0.1" `
        "-Dcarebridge.rabbitmq.port=5673" `
        "-Dcarebridge.audit.consumer.enabled=false" `
        "-Dcarebridge.audit.scheduler.enabled=false" `
        "-Djunit.jupiter.execution.parallel.enabled=false"

    if ($LASTEXITCODE -ne 0) {
        throw "Audit Service tests failed"
    }

    Write-Host "`nAUDIT TEST EXECUTION COMPLETED" `
        -ForegroundColor Green
}
finally {
    foreach ($name in $backup.Keys) {
        [Environment]::SetEnvironmentVariable(
            $name,
            $backup[$name],
            "Process"
        )
    }

    Pop-Location
}
