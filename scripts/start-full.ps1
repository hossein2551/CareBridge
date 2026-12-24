param(
    [switch]$SkipBuild
)

$ErrorActionPreference = "Stop"
Set-Location (Join-Path $PSScriptRoot "..")

$envFile = ".env.full.local"

if (-not (Test-Path $envFile)) {
    $existingVolumes = docker volume ls --filter "label=com.docker.compose.project=carebridge-full" --format "{{.Name}}"

    if ($LASTEXITCODE -ne 0) {
        throw "Docker volume check failed"
    }

    if ($existingVolumes) {
        throw "Existing volumes found. Restore the original credentials file."
    }

    git check-ignore -q -- $envFile

    if ($LASTEXITCODE -ne 0) {
        throw "Credentials file is not ignored by Git"
    }

    $names = @(
        "FULL_API_DB_PASSWORD",
        "FULL_NOTIFICATION_DB_PASSWORD",
        "FULL_AUDIT_DB_PASSWORD",
        "FULL_RABBITMQ_PASSWORD",
        "FULL_KEYCLOAK_ADMIN_PASSWORD",
        "FULL_GRAFANA_ADMIN_PASSWORD"
    )

    $lines = foreach ($name in $names) {
        "$name=$([Guid]::NewGuid().ToString('N'))"
    }

    [System.IO.File]::WriteAllText(
        (Join-Path (Get-Location).Path $envFile),
        ($lines -join "`n") + "`n",
        [System.Text.UTF8Encoding]::new($false)
    )

    Write-Host "Local credentials generated" -ForegroundColor Green
}

foreach ($line in Get-Content $envFile) {
    if ($line -match '^(FULL_[A-Z_]+)=([a-zA-Z0-9]+)$') {
        [Environment]::SetEnvironmentVariable(
            $Matches[1], $Matches[2], "Process"
        )
    }
}

$ErrorActionPreference = "Continue"

$services = @(
    "carebridge-api",
    "carebridge-notification-service",
    "carebridge-audit-service"
)

if (-not $SkipBuild) {
    foreach ($service in $services) {
        Write-Host "Building $service..." -ForegroundColor Cyan

        mvn -B -f "$service/pom.xml" package "-DskipTests" "-DskipITs=true"

        if ($LASTEXITCODE -ne 0) {
            throw "Maven build failed: $service"
        }

        docker build -f "$service/src/main/docker/Dockerfile.jvm" -t "${service}:2.0" $service

        if ($LASTEXITCODE -ne 0) {
            throw "Docker build failed: $service"
        }
    }

    docker compose --env-file $envFile -p carebridge-full -f docker-compose.full.yml build web

    if ($LASTEXITCODE -ne 0) {
        throw "Frontend build failed"
    }
}

docker compose --env-file $envFile -p carebridge-full -f docker-compose.full.yml --profile monitoring up -d --wait --wait-timeout 240

if ($LASTEXITCODE -ne 0) {
    throw "CareBridge startup failed"
}

foreach ($port in @(8181, 8182, 8183)) {
    $ready = $false

    for ($i = 0; $i -lt 60; $i++) {
        try {
            $response = Invoke-WebRequest "http://localhost:$port/q/metrics" -UseBasicParsing -TimeoutSec 5 -ErrorAction Stop

            if ($response.StatusCode -eq 200) {
                $ready = $true
                break
            }
        }
        catch {}

        Start-Sleep -Seconds 2
    }

    if (-not $ready) {
        throw "Backend readiness check failed on port $port"
    }

    Write-Host "Backend port $port READY" -ForegroundColor Green
}

Write-Host "CAREBRIDGE FULL STACK STARTED" -ForegroundColor Green
Write-Host "Frontend:   http://localhost:5174"
Write-Host "Keycloak:   http://localhost:8280"
Write-Host "RabbitMQ:   http://localhost:15674"
Write-Host "Prometheus: http://localhost:9091"
Write-Host "Grafana:    http://localhost:3002"
