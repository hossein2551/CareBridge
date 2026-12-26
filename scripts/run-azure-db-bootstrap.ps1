param(
    [string]$ResourceGroup = "carebridge-dev-rg",

    [string]$JobName = "carebridge-dev-db-bootstrap",

    [ValidateRange(60, 1800)]
    [int]$TimeoutSeconds = 900,

    [switch]$Apply
)

$ErrorActionPreference = "Stop"

if (-not $Apply) {
    Write-Host "DRY RUN - DATABASE JOB NOT STARTED"
    Write-Host "Resource group: $ResourceGroup"
    Write-Host "Job: $JobName"
    return
}

$result = az containerapp job start `
    --name $JobName `
    --resource-group $ResourceGroup `
    --output json

if ($LASTEXITCODE -ne 0) {
    throw "Database bootstrap job failed to start"
}

$execution = ($result -join "`n") | ConvertFrom-Json
$executionName = $execution.name

if (-not $executionName) {
    throw "Missing job execution name"
}

$deadline = (Get-Date).AddSeconds($TimeoutSeconds)

while ((Get-Date) -lt $deadline) {
    $status = az containerapp job execution show `
        --name $JobName `
        --resource-group $ResourceGroup `
        --job-execution-name $executionName `
        --query properties.status `
        --output tsv

    if ($LASTEXITCODE -ne 0) {
        throw "Unable to retrieve job execution status"
    }

    Write-Host "DATABASE BOOTSTRAP: $status"

    switch ($status) {
        "Succeeded" {
            Write-Host "DATABASE BOOTSTRAP COMPLETED" -ForegroundColor Green
            return
        }

        "Failed" {
            throw "Database bootstrap failed. Applications must not be deployed."
        }

        "Stopped" {
            throw "Database bootstrap stopped"
        }
    }

    Start-Sleep -Seconds 10
}

throw "Database bootstrap verification timed out"
