$ErrorActionPreference = "Stop"

$base = "http://localhost:8280"
$adminApi = "$base/admin/realms/carebridge"
$tokenUrl = "$base/realms/carebridge/protocol/openid-connect/token"
$api = "http://localhost:8181/api/patients"
$auditApi = "http://localhost:8183/api/audit/events"

if (-not $env:FULL_KEYCLOAK_ADMIN_PASSWORD) {
    throw "Keycloak admin password missing"
}

$adminToken = (Invoke-RestMethod -Method Post `
    -Uri "$base/realms/master/protocol/openid-connect/token" `
    -Body @{
        grant_type = "password"
        client_id = "admin-cli"
        username = "admin"
        password = $env:FULL_KEYCLOAK_ADMIN_PASSWORD
    }).access_token

$headers = @{ Authorization = "Bearer $adminToken" }

$name = "audience-test-" + [guid]::NewGuid().ToString("N")
$secret = [guid]::NewGuid().ToString("N")
$id = $null

function Assert-Status($uri, $token, $expected) {
    $requestHeaders = @{}

    if ($token) {
        $requestHeaders.Authorization = "Bearer $token"
    }

    try {
        $response = Invoke-WebRequest `
            -Uri $uri `
            -Headers $requestHeaders `
            -UseBasicParsing `
            -TimeoutSec 15 `
            -ErrorAction Stop

        $actual = [int]$response.StatusCode
    }
    catch {
        if (-not $_.Exception.Response) { throw }
        $actual = [int]$_.Exception.Response.StatusCode
    }

    if ($actual -ne $expected) {
        throw "Expected HTTP $expected but received $actual"
    }
}

function Get-TestToken {
    (Invoke-RestMethod -Method Post -Uri $tokenUrl -Body @{
        grant_type = "client_credentials"
        client_id = $name
        client_secret = $secret
    }).access_token
}

function Get-Claims($token) {
    $payload = $token.Split('.')[1].Replace('-', '+').Replace('_', '/')
    $payload += '=' * ((4 - $payload.Length % 4) % 4)

    [Text.Encoding]::UTF8.GetString(
        [Convert]::FromBase64String($payload)
    ) | ConvertFrom-Json
}

function Add-Audience($audience) {
    $mapper = @{
        name = "test-$audience"
        protocol = "openid-connect"
        protocolMapper = "oidc-audience-mapper"
        config = @{
            "included.client.audience" = $audience
            "access.token.claim" = "true"
            "id.token.claim" = "false"
        }
    }

    Invoke-RestMethod -Method Post `
        -Uri "$adminApi/clients/$id/protocol-mappers/models" `
        -Headers $headers `
        -ContentType "application/json" `
        -Body ($mapper | ConvertTo-Json -Depth 10) | Out-Null
}

try {
    $client = @{
        clientId = $name
        enabled = $true
        protocol = "openid-connect"
        publicClient = $false
        secret = $secret
        serviceAccountsEnabled = $true
        standardFlowEnabled = $false
        directAccessGrantsEnabled = $false
        fullScopeAllowed = $true
        defaultClientScopes = @("roles")
        optionalClientScopes = @()
    }

    Invoke-RestMethod -Method Post `
        -Uri "$adminApi/clients" `
        -Headers $headers `
        -ContentType "application/json" `
        -Body ($client | ConvertTo-Json -Depth 10) | Out-Null

    $id = (Invoke-RestMethod `
        -Uri "$adminApi/clients?clientId=$name" `
        -Headers $headers).id

    if (-not $id) {
        throw "Temporary client missing"
    }

    $account = Invoke-RestMethod `
        -Uri "$adminApi/clients/$id/service-account-user" `
        -Headers $headers

    $role = Invoke-RestMethod `
        -Uri "$adminApi/roles/ADMIN" `
        -Headers $headers

    Invoke-RestMethod -Method Post `
        -Uri "$adminApi/users/$($account.id)/role-mappings/realm" `
        -Headers $headers `
        -ContentType "application/json" `
        -Body (ConvertTo-Json -InputObject @($role) -Depth 10) | Out-Null

    $token = Get-TestToken
    $claims = Get-Claims $token

    if ($claims.realm_access.roles -notcontains "ADMIN" -or
        $claims.aud -contains "carebridge-api" -or
        $claims.aud -contains "carebridge-audit-service") {
        throw "Unexpected initial token claims"
    }

    Assert-Status $api $token 401
    Assert-Status $auditApi $token 401

    Write-Host "Missing required audiences: PASSED"

    Add-Audience "carebridge-audit-service"

    $token = Get-TestToken
    $claims = Get-Claims $token

    if ($claims.aud -notcontains "carebridge-audit-service" -or
        $claims.aud -contains "carebridge-api") {
        throw "Incorrect audit-only token claims"
    }

    Assert-Status $api $token 401
    Assert-Status $auditApi $token 200

    Write-Host "Cross-service audience isolation: PASSED"

    Add-Audience "carebridge-api"

    $token = Get-TestToken
    $claims = Get-Claims $token

    if ($claims.aud -notcontains "carebridge-api" -or
        $claims.aud -notcontains "carebridge-audit-service") {
        throw "Required audiences missing"
    }

    Assert-Status $api $token 200
    Assert-Status $auditApi $token 200

    Write-Host "Correct audiences accepted: PASSED"

    Assert-Status $api $null 401
    Assert-Status $auditApi $null 401

    Write-Host "Anonymous access rejected: PASSED"

    Assert-Status $api "invalid-token" 401
    Assert-Status $auditApi "invalid-token" 401

    Write-Host "Malformed JWT rejected: PASSED"

    Assert-Status "http://localhost:8181/fhir/metadata" $null 200
    Assert-Status "http://localhost:8181/hello" $null 200

    Write-Host "Explicit public endpoints: PASSED"
}
finally {
    if ($id) {
        Invoke-RestMethod -Method Delete `
            -Uri "$adminApi/clients/$id" `
            -Headers $headers | Out-Null

        Write-Host "Temporary test client removed"
    }
}

Write-Host "ALL JWT SECURITY E2E TESTS PASSED" -ForegroundColor Green
