param(
    [Parameter(Mandatory)]
    [string]$RegistryName,

    [Parameter(Mandatory)]
    [string]$KeycloakUrl,

    [Parameter(Mandatory)]
    [string]$ImageTag,

    [switch]$Publish
)

$ErrorActionPreference = "Stop"
Set-Location (Join-Path $PSScriptRoot "..")

if ($KeycloakUrl -notmatch '^https://[^/]+$') {
    throw "KeycloakUrl must be an HTTPS origin"
}

if ($ImageTag -notmatch '^[a-zA-Z0-9_][a-zA-Z0-9_.-]{0,127}$') {
    throw "Invalid image tag"
}

function Assert-ExitCode {
    param([string]$Message)

    if ($LASTEXITCODE -ne 0) {
        throw $Message
    }
}

$backendServices = @(
    "carebridge-api",
    "carebridge-notification-service",
    "carebridge-audit-service"
)

$images = @()

foreach ($service in $backendServices) {
    Push-Location $service

    try {
        mvn -B package -DskipTests -DskipITs=true
        Assert-ExitCode "Maven build failed: $service"

        docker build -f src/main/docker/Dockerfile.jvm `
            -t "${service}:${ImageTag}" .

        Assert-ExitCode "Docker build failed: $service"
    }
    finally {
        Pop-Location
    }

    $images += $service
}

$customImages = @(
    @{
        Name = "carebridge-keycloak-azure"
        Dockerfile = "infrastructure/azure/keycloak/Dockerfile"
    }
    @{
        Name = "carebridge-rabbitmq-azure"
        Dockerfile = "infrastructure/azure/rabbitmq/Dockerfile"
    }
    @{
        Name = "carebridge-db-bootstrap"
        Dockerfile = "infrastructure/azure/postgresql/Dockerfile"
    }
    @{
        Name = "carebridge-web-azure"
        Dockerfile = "infrastructure/azure/web/Dockerfile"
    }
)

foreach ($image in $customImages) {
    $buildArgs = @(
        "build",
        "-f", $image.Dockerfile,
        "-t", "$($image.Name):${ImageTag}"
    )

    if ($image.Name -eq "carebridge-web-azure") {
        $buildArgs += @(
            "--build-arg",
            "VITE_KEYCLOAK_URL=$KeycloakUrl"
        )
    }

    $buildArgs += "."

    docker @buildArgs
    Assert-ExitCode "Docker build failed: $($image.Name)"

    $images += $image.Name
}

foreach ($image in $images) {
    docker image inspect "${image}:${ImageTag}" `
        --format '{{.Id}}' | Out-Null

    Assert-ExitCode "Missing image: $image"

    Write-Host "PASS: $image" -ForegroundColor Green
}

foreach ($image in $images) {
    Write-Host "SECURITY SCAN: $image" -ForegroundColor Cyan

    docker run --rm `
        -v /var/run/docker.sock:/var/run/docker.sock `
        -v carebridge-trivy-cache:/root/.cache/ `
        aquasec/trivy:0.69.3 image `
        --scanners vuln `
        --severity HIGH,CRITICAL `
        --exit-code 1 `
        --no-progress `
        "${image}:${ImageTag}"

    Assert-ExitCode "Security scan failed: $image"
}

Write-Host "ALL SECURITY SCANS PASSED" -ForegroundColor Green

if (-not $Publish) {
    Write-Host "ALL SEVEN AZURE IMAGES VERIFIED" -ForegroundColor Green
    return
}

$loginServer = az acr show `
    --name $RegistryName `
    --query loginServer -o tsv

Assert-ExitCode "ACR lookup failed"

az acr login --name $RegistryName
Assert-ExitCode "ACR login failed"

foreach ($image in $images) {
    $source = "${image}:${ImageTag}"
    $destination = "$loginServer/${image}:${ImageTag}"

    docker tag $source $destination
    Assert-ExitCode "Image tagging failed: $image"

    docker push $destination
    Assert-ExitCode "Image publishing failed: $image"

    Write-Host "PUBLISHED: $destination" -ForegroundColor Green
}

Write-Host "ALL SEVEN IMAGES PUBLISHED" -ForegroundColor Green
