param(
    [string]$ResourceGroup = "carebridge-dev-rg",
    [string]$WorkspaceName = "carebridge-dev-logs",

    [ValidateSet(
        "all",
        "application-logs",
        "application-errors",
        "system-events",
        "log-volume",
        "error-trends"
    )]
    [string]$Query = "all",

    [switch]$Apply
)

$ErrorActionPreference = "Stop"

$directory = Join-Path $PSScriptRoot "../infrastructure/azure/monitoring"

$files = @(Get-ChildItem $directory -Filter "*.kql")

if ($Query -ne "all") {
    $files = @($files | Where-Object BaseName -eq $Query)
}

if ($files.Count -eq 0) {
    throw "No monitoring queries found"
}

if (-not $Apply) {
    foreach ($file in $files) {
        Write-Host "PLANNED QUERY: $($file.BaseName)"
    }

    Write-Host "DRY RUN - NO AZURE REQUESTS"
    return
}

$workspaceId = az monitor log-analytics workspace show `
    --resource-group $ResourceGroup `
    --workspace-name $WorkspaceName `
    --query customerId `
    --output tsv

if ($LASTEXITCODE -ne 0 -or -not $workspaceId) {
    throw "Log Analytics workspace lookup failed"
}

foreach ($file in $files) {
    Write-Host "`nQUERY: $($file.BaseName)" -ForegroundColor Cyan

    $kql = Get-Content $file.FullName -Raw

    az monitor log-analytics query `
        --workspace $workspaceId `
        --analytics-query $kql `
        --output json

    if ($LASTEXITCODE -ne 0) {
        throw "Monitoring query failed: $($file.BaseName)"
    }
}

Write-Host "MONITORING QUERIES COMPLETED" -ForegroundColor Green
