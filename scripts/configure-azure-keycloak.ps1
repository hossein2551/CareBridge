param(
    [Parameter(Mandatory)]
    [string]$KeycloakUrl,

    [Parameter(Mandatory)]
    [string]$WebOrigin,

    [switch]$Apply
)

$ErrorActionPreference = "Stop"

foreach ($url in @($KeycloakUrl, $WebOrigin)) {
    if ($url -notmatch '^https://[a-zA-Z0-9.-]+$') {
        throw "Invalid HTTPS origin: $url"
    }
}

if (-not $Apply) {
    Write-Host "DRY RUN - NO KEYCLOAK CHANGES"
    Write-Host "Keycloak: $KeycloakUrl"
    Write-Host "Redirect URI: $WebOrigin/*"
    Write-Host "Web origin: $WebOrigin"
    return
}

if (-not $env:AZURE_KEYCLOAK_ADMIN_PASSWORD) {
    throw "Keycloak administrator password is required"
}

try {
    $token = Invoke-RestMethod `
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
        Authorization = "Bearer $($token.access_token)"
    }

    $base = "$KeycloakUrl/admin/realms/carebridge"

    $clients = @(Invoke-RestMethod `
        -Uri "$base/clients?clientId=carebridge-web" `
        -Headers $headers)

    if ($clients.Count -ne 1) {
        throw "Expected exactly one carebridge-web client"
    }

    $clientId = $clients[0].id

    $client = Invoke-RestMethod `
        -Uri "$base/clients/$clientId" `
        -Headers $headers

    $client.redirectUris = @("$WebOrigin/*")
    $client.webOrigins = @($WebOrigin)
    $client.rootUrl = $WebOrigin
    $client.baseUrl = $WebOrigin

    Invoke-RestMethod `
        -Method Put `
        -Uri "$base/clients/$clientId" `
        -Headers $headers `
        -ContentType "application/json" `
        -Body ($client | ConvertTo-Json -Depth 30) | Out-Null

    $verified = Invoke-RestMethod `
        -Uri "$base/clients/$clientId" `
        -Headers $headers

    if (@($verified.redirectUris).Count -ne 1 -or
        $verified.redirectUris[0] -ne "$WebOrigin/*" -or
        @($verified.webOrigins).Count -ne 1 -or
        $verified.webOrigins[0] -ne $WebOrigin) {
        throw "Keycloak configuration verification failed"
    }

    Write-Host "KEYCLOAK AZURE CONFIGURATION VERIFIED" -ForegroundColor Green
}
finally {
    Remove-Variable token, headers -ErrorAction SilentlyContinue
}
