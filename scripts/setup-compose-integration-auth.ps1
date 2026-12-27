$ErrorActionPreference = "Stop"

$baseUrl = "http://localhost:8280"

if (-not $env:FULL_KEYCLOAK_ADMIN_PASSWORD) {
    throw "FULL_KEYCLOAK_ADMIN_PASSWORD is required"
}

$password = $env:FULL_KEYCLOAK_ADMIN_PASSWORD

$token = Invoke-RestMethod `
    -Method Post `
    -Uri "$baseUrl/realms/master/protocol/openid-connect/token" `
    -ContentType "application/x-www-form-urlencoded" `
    -Body @{
        client_id = "admin-cli"
        grant_type = "password"
        username = "admin"
        password = $password
    }

$headers = @{
    Authorization = "Bearer $($token.access_token)"
}

$admin = "$baseUrl/admin/realms/carebridge"

function Get-Client {
    param([string]$ClientId)

    $result = Invoke-RestMethod `
        -Uri "$admin/clients?clientId=$ClientId" `
        -Headers $headers

    $result | Where-Object {
        $_.clientId -eq $ClientId
    }
}

function Send-Json {
    param(
        [string]$Method,
        [string]$Uri,
        $Body
    )

    $json = $Body | ConvertTo-Json -Depth 30

    Invoke-RestMethod `
        -Method $Method `
        -Uri $Uri `
        -Headers $headers `
        -ContentType "application/json" `
        -Body ([Text.Encoding]::UTF8.GetBytes($json))
}

$audience = "carebridge-integration-service"
$client = @(Get-Client $audience)

if ($client.Count -eq 0) {
    Send-Json Post "$admin/clients" @{
        clientId = $audience
        enabled = $true
        protocol = "openid-connect"
        publicClient = $false
        standardFlowEnabled = $false
        implicitFlowEnabled = $false
        directAccessGrantsEnabled = $false
        serviceAccountsEnabled = $false
    } | Out-Null
}

$client = @(Get-Client $audience)

if ($client.Count -ne 1 -or
    -not $client[0].enabled -or
    $client[0].publicClient -or
    $client[0].standardFlowEnabled -or
    $client[0].implicitFlowEnabled -or
    $client[0].directAccessGrantsEnabled -or
    $client[0].serviceAccountsEnabled) {
    throw "Unexpected integration client configuration"
}

foreach ($clientId in @(
    "carebridge-web",
    "carebridge-e2e"
)) {
    $target = @(Get-Client $clientId)

    if ($target.Count -ne 1) {
        throw "Expected one client: $clientId"
    }

    $uri = "$admin/clients/$($target[0].id)/protocol-mappers/models"

    $mappers = Invoke-RestMethod `
        -Uri $uri `
        -Headers $headers

    $existing = @($mappers | Where-Object {
        $_.name -eq "integration-service-audience"
    })

    $mapper = @{
        name = "integration-service-audience"
        protocol = "openid-connect"
        protocolMapper = "oidc-audience-mapper"
        config = @{
            "included.client.audience" = $audience
            "access.token.claim" = "true"
            "id.token.claim" = "false"
            "introspection.token.claim" = "true"
        }
    }

    if ($existing.Count -eq 0) {
        Send-Json Post $uri $mapper | Out-Null
    }
    elseif ($existing.Count -eq 1) {
        $mapper.id = $existing[0].id

        Send-Json Put `
            "$uri/$($existing[0].id)" `
            $mapper | Out-Null
    }
    else {
        throw "Duplicate audience mappers: $clientId"
    }

    $verified = @(
        Invoke-RestMethod -Uri $uri -Headers $headers |
            Where-Object {
                $_.name -eq "integration-service-audience" -and
                $_.protocolMapper -eq "oidc-audience-mapper" -and
                $_.config.'included.client.audience' -eq $audience -and
                $_.config.'access.token.claim' -eq "true" -and
                $_.config.'id.token.claim' -eq "false"
            }
    )

    if ($verified.Count -ne 1) {
        throw "Audience verification failed: $clientId"
    }

    Write-Host "$clientId AUDIENCE VERIFIED" `
        -ForegroundColor Green
}


Write-Host "COMPOSE INTEGRATION AUTH READY" -ForegroundColor Green
