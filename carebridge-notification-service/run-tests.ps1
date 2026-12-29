$ErrorActionPreference = "Stop"

Set-Location $PSScriptRoot

if ([string]::IsNullOrWhiteSpace($env:NOTIFICATION_DB_PASSWORD)) {
    throw "NOTIFICATION_DB_PASSWORD is missing"
}

$backup = @{}

try {
    Get-ChildItem Env: |
        Where-Object {
            $_.Name -like "QUARKUS_DATASOURCE_*"
        } |
        ForEach-Object {
            $backup[$_.Name] = $_.Value
            Remove-Item "Env:$($_.Name)"
        }

    Write-Host "Running isolated Notification Service tests" -ForegroundColor Green

    mvn clean test `
        "-Dquarkus.datasource.jdbc.url=jdbc:postgresql://127.0.0.1:5432/carebridge_notification_test_db" `
        "-Dquarkus.datasource.username=carebridge_notification_user" `
        "-Dcarebridge.notification.consumer.enabled=false" `
        "-Djunit.jupiter.execution.parallel.enabled=false"

    if ($LASTEXITCODE -ne 0) {
        throw "Tests failed with exit code $LASTEXITCODE"
    }
} finally {
    foreach ($name in $backup.Keys) {
        Set-Item "Env:$name" $backup[$name]
    }

    Write-Host "Original environment restored" -ForegroundColor Green
}
