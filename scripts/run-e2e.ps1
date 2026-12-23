$ErrorActionPreference = "Stop"

$api = "http://localhost:8181/api"
$auditApi = "http://localhost:8183/api/audit/events"
$suffix = [Guid]::NewGuid().ToString("N").Substring(0, 10)

if (-not $env:FULL_E2E_CLIENT_SECRET) {
    throw "FULL_E2E_CLIENT_SECRET is required"
}

$token = (Invoke-RestMethod `
    -Method Post `
    -Uri "http://localhost:8280/realms/carebridge/protocol/openid-connect/token" `
    -Body @{
        grant_type = "client_credentials"
        client_id = "carebridge-e2e"
        client_secret = $env:FULL_E2E_CLIENT_SECRET
    }).access_token

$headers = @{ Authorization = "Bearer $token" }

function Post-Json($path, $body) {
    Invoke-RestMethod `
        -Method Post `
        -Uri "$api/$path" `
        -Headers $headers `
        -ContentType "application/json" `
        -Body ($body | ConvertTo-Json -Compress)
}

function Query($service, $user, $db, $sql) {
    $result = docker compose -p carebridge-full -f docker-compose.full.yml exec -T $service psql -U $user -d $db -X -A -t -v ON_ERROR_STOP=1 -c $sql

    if ($LASTEXITCODE -ne 0) {
        throw "Database query failed: $service"
    }

    return $result
}

$unit = Post-Json "healthcare-units" @{
    name = "E2E Unit $suffix"
    city = "Kalmar"
    organizationCode = "E2E-$suffix"
}

$patient = Post-Json "patients" @{
    firstName = "Synthetic"
    lastName = "Patient-$suffix"
    birthYear = 2000
    healthcareUnitId = $unit.id
}

$appointment = Post-Json "appointments" @{
    patientId = $patient.id
    healthcareUnitId = $unit.id
    appointmentTime = (Get-Date).AddDays(7).ToString("yyyy-MM-ddTHH:mm:ss")
}

$id = $appointment.id

if (-not $id -or "$id" -notmatch '^\d+$') {
    throw "Appointment ID missing"
}

$passed = $false

for ($i = 0; $i -lt 60; $i++) {
    $notification = Query "notification-db" "carebridge_notification_user" "carebridge_notification_db" "SELECT event_id FROM notifications WHERE appointment_id = $id AND event_type = 'AppointmentCreated';"

    $audit = Query "audit-db" "carebridge_audit_user" "carebridge_audit_db" "SELECT event_id FROM audit_events WHERE aggregate_id = '$id' AND event_type = 'AppointmentCreated';"

    if ($notification -and $audit -and
        @($notification).Count -eq 1 -and
        @($audit).Count -eq 1 -and
        $notification -eq $audit) {
        $passed = $true
        break
    }

    Start-Sleep -Seconds 2
}

if (-not $passed) {
    throw "Event delivery verification failed"
}

Write-Host "Distributed event delivery: PASSED"

$event = Invoke-RestMethod `
    -Uri "$auditApi/$audit" `
    -Headers $headers

if ($event.eventId -ne $audit -or
    $event.aggregateId -ne $id -or
    $event.eventType -ne "AppointmentCreated") {
    throw "Audit event verification failed"
}

$from = ([DateTimeOffset]::Parse($event.recordedAt)).AddMinutes(-5).UtcDateTime.ToString("yyyy-MM-ddTHH:mm:ssZ")
$to = ([DateTimeOffset]::Parse($event.recordedAt)).AddMinutes(5).UtcDateTime.ToString("yyyy-MM-ddTHH:mm:ssZ")

$queries = [ordered]@{
    "Recent events" = "${auditApi}?limit=20"
    "Aggregate filter" = "$auditApi/aggregate?type=Appointment&id=$id&limit=100"
    "Event type filter" = "$auditApi/type?eventType=AppointmentCreated&limit=100"
    "Healthcare unit filter" = "$auditApi/healthcare-unit?id=$($unit.id)&limit=100"
    "Time range filter" = "$auditApi/time-range?from=$from&to=$to&limit=100"
}

foreach ($name in $queries.Keys) {
    $result = @(Invoke-RestMethod -Uri $queries[$name] -Headers $headers)

    if ($result.eventId -notcontains $audit) {
        throw "$name failed"
    }

    Write-Host "${name}: PASSED"
}

try {
    Invoke-RestMethod -Uri $auditApi | Out-Null
    throw "Anonymous request unexpectedly succeeded"
}
catch {
    if (-not $_.Exception.Response -or
        [int]$_.Exception.Response.StatusCode -ne 401) {
        throw
    }
}

Write-Host "Anonymous access rejected: PASSED"
Write-Host "ALL AUTHENTICATED E2E TESTS PASSED" -ForegroundColor Green
