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

$expectedUrl = "jdbc:postgresql://127.0.0.1:5432/carebridge_audit_db"

if (
    -not [string]::IsNullOrWhiteSpace($env:AUDIT_DB_URL) -and
    $env:AUDIT_DB_URL -ne $expectedUrl
) {
    throw "Unexpected Audit development database URL"
}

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

    Write-Host "Starting CareBridge Audit Service" -ForegroundColor Cyan
    Write-Host "Database: carebridge_audit_db"
    Write-Host "Database user: carebridge_audit_user"

    mvn quarkus:dev `
        "-Dquarkus.datasource.jdbc.url=$expectedUrl" `
        "-Dquarkus.datasource.username=carebridge_audit_user"

    if ($LASTEXITCODE -ne 0) {
        throw "Audit Service failed"
    }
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
