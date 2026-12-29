param(
    [Parameter(Mandatory)]
    [string]$WebOrigin,

    [Parameter(Mandatory)]
    [string]$KeycloakUrl,

    [switch]$Apply
)

$ErrorActionPreference = "Stop"

$WebOrigin = $WebOrigin.TrimEnd("/")
$KeycloakUrl = $KeycloakUrl.TrimEnd("/")

foreach ($url in @($WebOrigin, $KeycloakUrl)) {
    if ($url -notmatch '^https://[a-zA-Z0-9.-]+$') {
        throw "An HTTPS origin is required"
    }
}

if (-not $Apply) {
    Write-Host "DRY RUN - NO AZURE REQUESTS"
    return
}

if (-not $env:AZURE_E2E_CLIENT_SECRET) {
    throw "AZURE_E2E_CLIENT_SECRET is required"
}

$null = Invoke-RestMethod "$WebOrigin/gateway/health"

$token = Invoke-RestMethod `
    -Method Post `
    -Uri "$KeycloakUrl/realms/carebridge/protocol/openid-connect/token" `
    -ContentType "application/x-www-form-urlencoded" `
    -Body @{
        grant_type = "client_credentials"
        client_id = "carebridge-e2e"
        client_secret = $env:AZURE_E2E_CLIENT_SECRET
    }

if (-not $token.access_token) {
    throw "Authentication failed"
}

$headers = @{
    Authorization = "Bearer $($token.access_token)"
}

try {
    foreach ($path in @("/api/patients", "/api/audit/events")) {
        $null = Invoke-RestMethod `
            -Uri "$WebOrigin$path" `
            -Headers $headers

        Write-Host "PASS: Authenticated access: $path"

        $status = 0

        try {
            $response = Invoke-WebRequest `
                -Uri "$WebOrigin$path" `
                -UseBasicParsing

            $status = [int]$response.StatusCode
        }
        catch {
            if (-not $_.Exception.Response) {
                throw
            }

            $status = [int]$_.Exception.Response.StatusCode
        }

        if ($status -ne 401) {
            throw "Expected HTTP 401 for $path, received $status"
        }

        Write-Host "PASS: Anonymous access rejected: $path"
    }

    $metadata = Invoke-RestMethod "$WebOrigin/metadata"

    if ($metadata.resourceType -ne "CapabilityStatement" -or
        $metadata.fhirVersion -ne "4.0.1") {
        throw "Invalid FHIR metadata"
    }

    Write-Host "PASS: FHIR R4 metadata"
}
finally {
    Remove-Variable token, headers -ErrorAction SilentlyContinue
}

Write-Host "AZURE AUTHENTICATED SMOKE TEST PASSED"
