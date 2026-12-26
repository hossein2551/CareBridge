param(
    [string]$ResourceGroup = "carebridge-dev-rg",

    [string]$ResourcePrefix = "carebridge-dev",

    [ValidateRange(60, 1800)]
    [int]$TimeoutSeconds = 900,

    [switch]$Apply
)

$ErrorActionPreference = "Stop"

$services = @(
    "rabbitmq",
    "keycloak",
    "api",
    "notification",
    "audit",
    "web"
)

if (-not $Apply) {
    Write-Host "DRY RUN - NO AZURE REQUESTS"

    foreach ($service in $services) {
        Write-Host "PLANNED CHECK: $ResourcePrefix-$service"
    }

    return
}

foreach ($service in $services) {
    $name = "$ResourcePrefix-$service"
    $deadline = (Get-Date).AddSeconds($TimeoutSeconds)
    $ready = $false

    while ((Get-Date) -lt $deadline) {
        $result = az containerapp show `
            --name $name `
            --resource-group $ResourceGroup `
            --output json

        if ($LASTEXITCODE -ne 0) {
            throw "Application lookup failed: $name"
        }

        $app = ($result -join "`n") | ConvertFrom-Json
        $properties = $app.properties

        if ($properties.provisioningState -eq "Failed") {
            throw "Application provisioning failed: $name"
        }

        if ($properties.provisioningState -eq "Succeeded" -and
            $properties.runningStatus -eq "Running" -and
            $properties.latestRevisionName -and
            $properties.latestRevisionName -eq $properties.latestReadyRevisionName) {

            $ready = $true
            break
        }

        Start-Sleep -Seconds 10
    }

    if (-not $ready) {
        throw "Application readiness timed out: $name"
    }

    Write-Host "READY: $name" -ForegroundColor Green
}

foreach ($service in @("web", "keycloak")) {
    $fqdn = az containerapp show `
        --name "$ResourcePrefix-$service" `
        --resource-group $ResourceGroup `
        --query properties.configuration.ingress.fqdn `
        --output tsv

    if ($LASTEXITCODE -ne 0 -or -not $fqdn) {
        throw "Ingress lookup failed: $service"
    }

    if ($service -eq "web") {
        $url = "https://$fqdn/gateway/health"
    }
    else {
        $url = "https://$fqdn/realms/carebridge/.well-known/openid-configuration"
    }

    $response = Invoke-WebRequest `
        -Uri $url `
        -UseBasicParsing `
        -TimeoutSec 30

    if ($response.StatusCode -ne 200) {
        throw "HTTPS verification failed: $service"
    }

    Write-Host "HTTPS VERIFIED: $service" -ForegroundColor Green
}

Write-Host "ALL AZURE APPLICATION READINESS CHECKS PASSED" -ForegroundColor Green
