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

    Write-Host "Starting isolated Notification Service" -ForegroundColor Green

    mvn quarkus:dev

    if ($LASTEXITCODE -ne 0) {
        throw "Notification Service exited with code $LASTEXITCODE"
    }
} finally {
    foreach ($name in $backup.Keys) {
        Set-Item "Env:$name" $backup[$name]
    }

    Write-Host "Original environment restored" -ForegroundColor Green
}
