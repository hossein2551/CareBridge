$ErrorActionPreference = "Stop"

$base = "http://localhost:8280"
$realm = "$base/admin/realms/carebridge"
$tokenUrl = "$base/realms/carebridge/protocol/openid-connect/token"
$gateway = "http://localhost:5174"
$clients = @()
$subjects = @()
$marker = [guid]::NewGuid().ToString("N").Substring(0,12)

if (-not $env:FULL_E2E_CLIENT_SECRET) {
    . "$PSScriptRoot\setup-e2e-auth.ps1"
}

Start-Sleep -Milliseconds 100
$adminToken = (Invoke-RestMethod -Method Post `
    -Uri "$base/realms/master/protocol/openid-connect/token" `
    -Body @{
        grant_type = "password"
        client_id = "admin-cli"
        username = "admin"
        password = $env:FULL_KEYCLOAK_ADMIN_PASSWORD
    }).access_token

$kcHeaders = @{ Authorization = "Bearer $adminToken" }

Start-Sleep -Milliseconds 100
$apiToken = (Invoke-RestMethod -Method Post `
    -Uri $tokenUrl -Body @{
        grant_type = "client_credentials"
        client_id = "carebridge-e2e"
        client_secret = $env:FULL_E2E_CLIENT_SECRET
    }).access_token

function Post-Api($route, $body) {
    Start-Sleep -Milliseconds 100
    Invoke-RestMethod -Method Post `
        -Uri "$gateway/api/$route" `
        -Headers @{ Authorization = "Bearer $apiToken" } `
        -ContentType "application/json" `
        -Body ($body | ConvertTo-Json -Depth 10)
}

function Invoke-Sql($sql) {
    $sql | docker exec -i carebridge-full-api-db-1 `
        psql -X -v ON_ERROR_STOP=1 `
        -U carebridge_user -d carebridge_db -At

    if ($LASTEXITCODE -ne 0) {
        throw "Database operation failed"
    }
}

function Assert-Status($route, $token, $expected) {
    $headers = @{}

    if ($token) {
        $headers.Authorization = "Bearer $token"
    }

    try {
        Start-Sleep -Milliseconds 100
        $response = Invoke-WebRequest `
            -Uri "$gateway/fhir/$route" `
            -Headers $headers -UseBasicParsing `
            -TimeoutSec 15

        $actual = [int]$response.StatusCode
    }
    catch {
        if (-not $_.Exception.Response) { throw }
        $actual = [int]$_.Exception.Response.StatusCode
    }

    if ($actual -ne $expected) {
        throw "$route expected $expected but received $actual"
    }
}

function Assert-Search($type, $id, $token, $expected) {
    Start-Sleep -Milliseconds 100
    $response = Invoke-WebRequest `
        -Uri "$gateway/fhir/${type}?_id=$id" `
        -Headers @{ Authorization = "Bearer $token" } `
        -UseBasicParsing

    $content = $response.Content

    if ($content -is [byte[]]) {
        $content = [Text.Encoding]::UTF8.GetString($content)
    }

    $bundle = $content | ConvertFrom-Json

    if ($bundle.resourceType -ne "Bundle" -or
        $bundle.type -ne "searchset" -or
        $bundle.total -ne $expected -or
        @($bundle.entry | Where-Object { $_ }).Count -ne $expected) {
        throw "$type search isolation failed"
    }

    if ($expected -eq 1 -and
        [string]$bundle.entry[0].resource.id -ne [string]$id) {
        throw "Unexpected resource returned"
    }
}

try {
    $fixtures = @()

    foreach ($suffix in @("A", "B")) {
        $unit = Post-Api "healthcare-units" @{
            name = "FHIR Security $marker $suffix"
            city = "Kalmar"
            organizationCode = "FS$marker$suffix"
        }

        $patient = Post-Api "patients" @{
            firstName = "Synthetic"
            lastName = "Security$marker$suffix"
            birthYear = 1990
            healthcareUnitId = $unit.id
        }

        $start = (Get-Date).Date.AddDays(7).AddHours(10)

        $appointment = Post-Api "appointments" @{
            patientId = $patient.id
            healthcareUnitId = $unit.id
            appointmentTime = $start.ToString("yyyy-MM-ddTHH:mm:ss")
            appointmentEndTime = $start.AddMinutes(30).ToString("yyyy-MM-ddTHH:mm:ss")
            appointmentTimeZone = "Europe/Stockholm"
        }

        $fixtures += @{
            Organization = $unit.id
            Patient = $patient.id
            Appointment = $appointment.id
        }
    }

    foreach ($type in @("Patient", "Organization", "Appointment")) {
        foreach ($fixture in $fixtures) {
            Assert-Status "$type/$($fixture[$type])" $apiToken 200
            Assert-Search $type $fixture[$type] $apiToken 1
        }

        Assert-Status $type $null 401
        Assert-Status $type "invalid-token" 401
    }

    Write-Host "ADMIN AND AUTHENTICATION: PASSED"

    foreach ($roleName in @("DOCTOR", "NURSE")) {

        $adminToken = (Invoke-RestMethod -Method Post `
            -Uri "$base/realms/master/protocol/openid-connect/token" `
            -Body @{
                grant_type = "password"
                client_id = "admin-cli"
                username = "admin"
                password = $env:FULL_KEYCLOAK_ADMIN_PASSWORD
            }).access_token

        $kcHeaders = @{ Authorization = "Bearer $adminToken" }

        $name = "fhir-security-$marker-$($roleName.ToLower())"
        $secret = [guid]::NewGuid().ToString("N")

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

        Start-Sleep -Milliseconds 100
        Invoke-RestMethod -Method Post `
            -Uri "$realm/clients" `
            -Headers $kcHeaders `
            -ContentType "application/json" `
            -Body ($client | ConvertTo-Json -Depth 10) | Out-Null

        Start-Sleep -Milliseconds 100
        $id = (Invoke-RestMethod `
            -Uri "$realm/clients?clientId=$name" `
            -Headers $kcHeaders).id

        if (-not $id) { throw "Test client missing" }

        $clients += $id

        Start-Sleep -Milliseconds 100
        $account = Invoke-RestMethod `
            -Uri "$realm/clients/$id/service-account-user" `
            -Headers $kcHeaders

        Start-Sleep -Milliseconds 100
        $role = Invoke-RestMethod `
            -Uri "$realm/roles/$roleName" `
            -Headers $kcHeaders

        Start-Sleep -Milliseconds 100
        Invoke-RestMethod -Method Post `
            -Uri "$realm/users/$($account.id)/role-mappings/realm" `
            -Headers $kcHeaders `
            -ContentType "application/json" `
            -Body (ConvertTo-Json -InputObject @($role) -Depth 10) | Out-Null

        $mapper = @{
            name = "carebridge-api-audience"
            protocol = "openid-connect"
            protocolMapper = "oidc-audience-mapper"
            config = @{
                "included.client.audience" = "carebridge-api"
                "access.token.claim" = "true"
                "id.token.claim" = "false"
            }
        }

        Start-Sleep -Milliseconds 100
        Invoke-RestMethod -Method Post `
            -Uri "$realm/clients/$id/protocol-mappers/models" `
            -Headers $kcHeaders `
            -ContentType "application/json" `
            -Body ($mapper | ConvertTo-Json -Depth 10) | Out-Null

        Start-Sleep -Milliseconds 100
        $token = (Invoke-RestMethod -Method Post `
            -Uri $tokenUrl -Body @{
                grant_type = "client_credentials"
                client_id = $name
                client_secret = $secret
            }).access_token

        $subject = ([guid]$account.id).ToString()
        $subjects += $subject

        foreach ($type in @("Patient", "Organization", "Appointment")) {
            Assert-Status "$type/$($fixtures[0][$type])" $token 403
            Assert-Search $type $fixtures[0][$type] $token 0
        }

        $unitId = [long]$fixtures[0].Organization

        Invoke-Sql "INSERT INTO staff_healthcare_units (keycloak_user_id, healthcare_unit_id) VALUES ('$subject', $unitId);" | Out-Null

        foreach ($type in @("Patient", "Organization", "Appointment")) {
            Assert-Status "$type/$($fixtures[0][$type])" $token 200
            Assert-Status "$type/$($fixtures[1][$type])" $token 403

            Assert-Search $type $fixtures[0][$type] $token 1
            Assert-Search $type $fixtures[1][$type] $token 0
        }

        Write-Host "$roleName UNIT ISOLATION: PASSED"
    }

    Assert-Status "metadata" $null 200

    Write-Host "PUBLIC METADATA: PASSED"
}
finally {
    foreach ($subject in $subjects) {
        Invoke-Sql "DELETE FROM staff_healthcare_units WHERE keycloak_user_id = '$subject';" | Out-Null
    }

    foreach ($id in $clients) {
        Start-Sleep -Milliseconds 100
        Invoke-RestMethod -Method Delete `
            -Uri "$realm/clients/$id" `
            -Headers $kcHeaders | Out-Null
    }
}

Write-Host "ALL FHIR JWT SECURITY TESTS PASSED" -ForegroundColor Green