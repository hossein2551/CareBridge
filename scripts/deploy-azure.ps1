param(
    [ValidateSet("infrastructure", "bootstrap", "applications", "all")]
    [string]$Phase = "all",

    [string]$ImageTag = "azure-dev",

    [switch]$Apply
)

$ErrorActionPreference = "Stop"
Set-Location (Join-Path $PSScriptRoot "..")

$resourceGroup = "carebridge-dev-rg"
$location = "swedencentral"
$template = "infrastructure/azure/main.bicep"

$requiredFiles = @(
    $template,
    "infrastructure/azure/parameters/dev.bicepparam",
    "scripts/initialize-azure-secrets.ps1",
    "scripts/publish-azure-images.ps1",
    "scripts/run-azure-db-bootstrap.ps1",
    "scripts/configure-azure-keycloak.ps1",
    "scripts/test-azure-readiness.ps1"
)

foreach ($file in $requiredFiles) {
    if (-not (Test-Path $file -PathType Leaf)) {
        throw "Required deployment file missing: $file"
    }
}

if ($ImageTag -notmatch '^[a-zA-Z0-9_][a-zA-Z0-9_.-]{0,127}$') {
    throw "Invalid image tag"
}

if ($Apply) {
    throw "Live deployment blocked pending cloud readiness and cost approval."
}

$deploymentPlan = [ordered]@{
    infrastructure = @(
        "Verify subscription, permissions and approved budget",
        "Deploy resource group infrastructure",
        "Initialize Key Vault secrets",
        "Verify managed identity permissions",
        "Build, scan and publish seven container images"
    )
    bootstrap = @(
        "Deploy database bootstrap job",
        "Initialize PostgreSQL roles and schemas",
        "Wait for successful job execution"
    )
    applications = @(
        "Deploy all six container applications",
        "Verify application readiness",
        "Configure Keycloak Azure origins",
        "Verify authentication and gateway routing",
        "Run end-to-end and recovery tests"
    )
}

Write-Host "DRY RUN - NO AZURE RESOURCES CREATED"
Write-Host "Resource group: $resourceGroup"
Write-Host "Location: $location"
Write-Host "Image tag: $ImageTag"

foreach ($stage in $deploymentPlan.Keys) {
    if ($Phase -ne "all" -and $Phase -ne $stage) {
        continue
    }

    Write-Host "`nPHASE: $stage" -ForegroundColor Cyan

    foreach ($step in $deploymentPlan[$stage]) {
        Write-Host "  - $step"
    }
}

Write-Host "`nDEPLOYMENT PLAN VALIDATED" -ForegroundColor Green
