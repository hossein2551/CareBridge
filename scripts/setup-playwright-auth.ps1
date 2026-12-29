$ErrorActionPreference = "Stop"

$base = "http://localhost:8280"
$api = "$base/admin/realms/carebridge"

$token = (Invoke-RestMethod `
    -Method Post `
    -Uri "$base/realms/master/protocol/openid-connect/token" `
    -Body @{
        grant_type = "password"
        client_id = "admin-cli"
        username = "admin"
        password = $env:FULL_KEYCLOAK_ADMIN_PASSWORD
    }).access_token

$headers = @{ Authorization = "Bearer $token" }

$env:E2E_USERNAME = "playwright-admin"
$env:E2E_PASSWORD = "Pw!" + [Guid]::NewGuid().ToString("N") + "9"

$response = Invoke-WebRequest `
    -UseBasicParsing `
    -Uri "$api/users?username=playwright-admin&exact=true" `
    -Headers $headers

if ($response.Content.Trim() -eq "[]") {

    $created = Invoke-WebRequest `
        -UseBasicParsing `
        -Method Post `
        -Uri "$api/users" `
        -Headers $headers `
        -ContentType "application/json" `
        -Body (@{
            username = $env:E2E_USERNAME
            enabled = $true
            emailVerified = $true
            firstName = "Playwright"
            lastName = "Test"
            email = "playwright@example.invalid"
            requiredActions = @()
        } | ConvertTo-Json)

    if ($created.StatusCode -ne 201) {
        throw "User creation failed"
    }

    $location = [string]($created.Headers["Location"] | Select-Object -First 1)
    $userId = ($location.TrimEnd("/") -split "/")[-1]

    Write-Host "PLAYWRIGHT USER CREATED" -ForegroundColor Green
}
else {
    $users = ConvertFrom-Json -InputObject $response.Content
    $userId = [string]($users | Select-Object -First 1).id
}

if ($userId -notmatch '^[a-fA-F0-9-]{36}$') {
    throw "Invalid Keycloak user ID"
}

Invoke-RestMethod `
    -Method Put `
    -Uri "$api/users/$userId/reset-password" `
    -Headers $headers `
    -ContentType "application/json" `
    -Body (@{
        type = "password"
        value = $env:E2E_PASSWORD
        temporary = $false
    } | ConvertTo-Json)

$role = Invoke-RestMethod `
    -Uri "$api/roles/ADMIN" `
    -Headers $headers

Invoke-RestMethod `
    -Method Post `
    -Uri "$api/users/$userId/role-mappings/realm" `
    -Headers $headers `
    -ContentType "application/json" `
    -Body (ConvertTo-Json -InputObject @($role) -Depth 10)

$user = Invoke-RestMethod `
    -Uri "$api/users/$userId" `
    -Headers $headers

if ($user.username -ne $env:E2E_USERNAME) {
    throw "Unexpected username"
}

$roles = Invoke-RestMethod `
    -Uri "$api/users/$userId/role-mappings/realm" `
    -Headers $headers

if ($roles.name -notcontains "ADMIN") {
    throw "ADMIN role missing"
}

Write-Host "PLAYWRIGHT USER CONFIGURED" -ForegroundColor Green
