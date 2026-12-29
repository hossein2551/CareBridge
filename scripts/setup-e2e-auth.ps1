$ErrorActionPreference = "Stop"

$base = "http://localhost:8280"

if (-not $env:FULL_KEYCLOAK_ADMIN_PASSWORD) {
    throw "FULL_KEYCLOAK_ADMIN_PASSWORD is required"
}

$adminToken = (Invoke-RestMethod `
    -Method Post `
    -Uri "$base/realms/master/protocol/openid-connect/token" `
    -Body @{
        grant_type = "password"
        client_id = "admin-cli"
        username = "admin"
        password = $env:FULL_KEYCLOAK_ADMIN_PASSWORD
    }).access_token

$headers = @{ Authorization = "Bearer $adminToken" }
$adminApi = "$base/admin/realms/carebridge"

$client = @(Invoke-RestMethod `
    -Uri "$adminApi/clients?clientId=carebridge-e2e" `
    -Headers $headers)

if ($client.Count -ne 1) {
    throw "E2E client not found"
}

$clientId = $client[0].id

$account = Invoke-RestMethod `
    -Uri "$adminApi/clients/$clientId/service-account-user" `
    -Headers $headers

$role = Invoke-RestMethod `
    -Uri "$adminApi/roles/ADMIN" `
    -Headers $headers

Invoke-RestMethod `
    -Method Post `
    -Uri "$adminApi/users/$($account.id)/role-mappings/realm" `
    -Headers $headers `
    -ContentType "application/json" `
    -Body (ConvertTo-Json -InputObject @($role) -Depth 10)

$env:FULL_E2E_CLIENT_SECRET = (Invoke-RestMethod `
    -Uri "$adminApi/clients/$clientId/client-secret" `
    -Headers $headers).value

if (-not $env:FULL_E2E_CLIENT_SECRET) {
    throw "E2E client secret missing"
}

Write-Host "E2E CLIENT CONFIGURED" -ForegroundColor Green
