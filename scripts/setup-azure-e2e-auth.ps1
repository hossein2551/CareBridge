param(
    [Parameter(Mandatory)]
    [string]$KeycloakUrl,

    [switch]$Apply
)

$ErrorActionPreference = "Stop"
$KeycloakUrl = $KeycloakUrl.TrimEnd("/")

if ($KeycloakUrl -notmatch '^https://[a-zA-Z0-9.-]+$') {
    throw "An HTTPS origin is required"
}

if (-not $Apply) {
    Write-Host "DRY RUN - NO AZURE REQUESTS"
    Write-Host "PLANNED: Authenticate Keycloak administrator"
    Write-Host "PLANNED: Locate E2E service account"
    Write-Host "PLANNED: Assign ADMIN role"
    Write-Host "PLANNED: Retrieve E2E client secret"
    Write-Host "PLANNED: Verify token roles and audiences"
    return
}

if (-not $env:AZURE_KEYCLOAK_ADMIN_PASSWORD) {
    throw "AZURE_KEYCLOAK_ADMIN_PASSWORD is required"
}

Remove-Item Env:AZURE_E2E_CLIENT_SECRET -ErrorAction SilentlyContinue

$adminToken = Invoke-RestMethod `
    -Method Post `
    -Uri "$KeycloakUrl/realms/master/protocol/openid-connect/token" `
    -ContentType "application/x-www-form-urlencoded" `
    -Body @{
        grant_type = "password"
        client_id = "admin-cli"
        username = "admin"
        password = $env:AZURE_KEYCLOAK_ADMIN_PASSWORD
    }

$headers = @{
    Authorization = "Bearer $($adminToken.access_token)"
}

$base = "$KeycloakUrl/admin/realms/carebridge"

try {
    $clients = @(Invoke-RestMethod `
        -Uri "$base/clients?clientId=carebridge-e2e" `
        -Headers $headers)

    if ($clients.Count -ne 1) {
        throw "Expected exactly one E2E client"
    }

    $client = $clients[0]

    if (-not $client.serviceAccountsEnabled -or $client.publicClient) {
        throw "Invalid E2E client configuration"
    }

    $account = Invoke-RestMethod `
        -Uri "$base/clients/$($client.id)/service-account-user" `
        -Headers $headers

    $role = Invoke-RestMethod `
        -Uri "$base/roles/ADMIN" `
        -Headers $headers

    $null = Invoke-RestMethod `
        -Method Post `
        -Uri "$base/users/$($account.id)/role-mappings/realm" `
        -Headers $headers `
        -ContentType "application/json" `
        -Body (ConvertTo-Json -InputObject @($role) -Depth 10)

    $secret = Invoke-RestMethod `
        -Uri "$base/clients/$($client.id)/client-secret" `
        -Headers $headers

    if (-not $secret.value) {
        throw "Client secret missing"
    }

    $token = Invoke-RestMethod `
        -Method Post `
        -Uri "$KeycloakUrl/realms/carebridge/protocol/openid-connect/token" `
        -ContentType "application/x-www-form-urlencoded" `
        -Body @{
            grant_type = "client_credentials"
            client_id = "carebridge-e2e"
            client_secret = $secret.value
        }

    $payload = $token.access_token.Split(".")[1]
    $payload = $payload.Replace("-", "+").Replace("_", "/")

    while ($payload.Length % 4 -ne 0) {
        $payload += "="
    }

    $claims = [Text.Encoding]::UTF8.GetString(
        [Convert]::FromBase64String($payload)
    ) | ConvertFrom-Json

    if ($claims.iss -ne "$KeycloakUrl/realms/carebridge") {
        throw "Unexpected token issuer"
    }

    if ($claims.realm_access.roles -notcontains "ADMIN") {
        throw "ADMIN role missing"
    }

    foreach ($audience in @("carebridge-api", "carebridge-audit-service")) {
        if (@($claims.aud) -notcontains $audience) {
            throw "Missing audience: $audience"
        }
    }

    $env:AZURE_E2E_CLIENT_SECRET = $secret.value

    Write-Host "PASS: Token issuer"
    Write-Host "PASS: ADMIN role"
    Write-Host "PASS: API audience"
    Write-Host "PASS: Audit audience"
    Write-Host "AZURE E2E AUTH CONFIGURED" -ForegroundColor Green
}
finally {
    Remove-Variable adminToken, headers, secret, token, payload, claims `
        -ErrorAction SilentlyContinue
}
