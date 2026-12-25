$ErrorActionPreference = "Stop"

$curlCommand = if ($env:OS -eq "Windows_NT") {
    "curl.exe"
} else {
    "curl"
}

$gateway = "http://localhost:5174"

if (-not $env:FULL_E2E_CLIENT_SECRET) {
    throw "E2E client secret missing"
}

$token = (Invoke-RestMethod -Method Post `
    -Uri "http://localhost:8280/realms/carebridge/protocol/openid-connect/token" `
    -Body @{
        grant_type = "client_credentials"
        client_id = "carebridge-e2e"
        client_secret = $env:FULL_E2E_CLIENT_SECRET
    }).access_token

function Assert-Status($path, $expected) {

    $actual = & $curlCommand --silent `
        --output $(if ($env:OS -eq "Windows_NT") { "NUL" } else { "/dev/null" }) `
        --write-out "%{http_code}" `
        --max-time 40 `
        --header "Authorization: Bearer $token" `
        "$gateway$path"

    if ($LASTEXITCODE -ne 0 -or
        ($expected -notcontains [int]$actual)) {

        throw "$path expected HTTP $expected, received $actual"
    }

    Write-Host "$path HTTP $actual : PASSED"
}

function Assert-Recovery($path) {

    for ($i = 0; $i -lt 90; $i++) {
        try {
            Assert-Status $path 200
            return
        }
        catch {
            Start-Sleep -Seconds 2
        }
    }

    throw "Service recovery failed: $path"
}

Assert-Status "/gateway/health" 200
Assert-Status "/api/healthcare-units" 200
Assert-Status "/api/audit/events" 200

try {
    docker compose -p carebridge-full `
        -f docker-compose.full.yml stop audit

    if ($LASTEXITCODE -ne 0) {
        throw "Audit stop failed"
    }

    Assert-Status "/api/audit/events" @(502, 504)
    Assert-Status "/api/healthcare-units" 200
    Assert-Status "/api/patients" 200
    Assert-Status "/fhir/metadata" 200
    Assert-Status "/gateway/health" 200

    Write-Host "AUDIT FAILURE ISOLATION PASSED" -ForegroundColor Green
}
finally {
    docker compose -p carebridge-full `
        -f docker-compose.full.yml start audit

    if ($LASTEXITCODE -ne 0) {
        throw "Audit restart failed"
    }
}

Assert-Recovery "/api/audit/events"

try {
    docker compose -p carebridge-full `
        -f docker-compose.full.yml stop api

    if ($LASTEXITCODE -ne 0) {
        throw "API stop failed"
    }

    Assert-Status "/api/healthcare-units" @(502, 504)
    Assert-Status "/fhir/metadata" @(502, 504)
    Assert-Status "/api/audit/events" 200
    Assert-Status "/gateway/health" 200

    Write-Host "CORE API FAILURE ISOLATION PASSED" -ForegroundColor Green
}
finally {
    docker compose -p carebridge-full `
        -f docker-compose.full.yml start api

    if ($LASTEXITCODE -ne 0) {
        throw "API restart failed"
    }
}

Assert-Recovery "/api/healthcare-units"

Assert-Status "/api/audit/events" 200
Assert-Status "/fhir/metadata" 200
Assert-Status "/gateway/health" 200

Write-Host "GATEWAY FAILURE ISOLATION AND RECOVERY PASSED" -ForegroundColor Green