$curlCommand = if ($env:OS -eq "Windows_NT") { "curl.exe" } else { "curl" }
$ErrorActionPreference = "Stop"

$api = "http://localhost:8181/api"
$suffix = [Guid]::NewGuid().ToString("N").Substring(0, 10)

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

$headers = @{ Authorization = "Bearer $token" }

function Post-Json($path, $body) {
    Invoke-RestMethod -Method Post `
        -Uri "$api/$path" `
        -Headers $headers `
        -ContentType "application/json" `
        -Body ($body | ConvertTo-Json -Compress)
}

function Query($service, $user, $db, $sql) {
    $result = docker compose -p carebridge-full `
        -f docker-compose.full.yml exec -T $service `
        psql -U $user -d $db -X -A -t `
        -v ON_ERROR_STOP=1 -c $sql

    if ($LASTEXITCODE -ne 0) {
        throw "Database query failed: $service"
    }

    return $result
}

function Assert-Health($port, $endpoint, $expected) {
    $url = "http://localhost:$port/q/health/$endpoint"
    $lastResponse = ""

    for ($i = 0; $i -lt 90; $i++) {
        $raw = & $curlCommand --silent --max-time 5 $url
        $lastResponse = $raw -join ""

        if ($LASTEXITCODE -eq 0 -and $lastResponse) {
            try {
                $result = $lastResponse | ConvertFrom-Json

                if ($result.status -eq $expected) {
                    Write-Host "${port}/${endpoint}: $expected VERIFIED" -ForegroundColor Green
                    return
                }
            }
            catch {}
        }

        Start-Sleep -Seconds 2
    }

    throw "Expected $expected at $url. Last response: $lastResponse"
}

$unit = Post-Json "healthcare-units" @{
    name = "Resilience Unit $suffix"
    city = "Kalmar"
    organizationCode = "RES-$suffix"
}

$patient = Post-Json "patients" @{
    firstName = "Synthetic"
    lastName = "Resilience-$suffix"
    birthYear = 2000
    healthcareUnitId = $unit.id
}

$appointments = @()
$events = @()
$start = (Get-Date).Date.AddDays(7).AddHours(8)

try {
    docker compose -p carebridge-full `
        -f docker-compose.full.yml stop rabbitmq

    if ($LASTEXITCODE -ne 0) {
        throw "RabbitMQ stop failed"
    }

    Assert-Health 8181 "group/messaging" "DOWN"
    Assert-Health 8181 "ready" "UP"

    for ($i = 0; $i -lt 8; $i++) {

        $time = $start.AddMinutes($i * 30)

        $appointment = Post-Json "appointments" @{
            patientId = $patient.id
            healthcareUnitId = $unit.id
            appointmentTime = $time.ToString("yyyy-MM-ddTHH:mm:ss")
            appointmentEndTime = $time.AddMinutes(30).ToString("yyyy-MM-ddTHH:mm:ss")
            appointmentTimeZone = "Europe/Stockholm"
        }

        if ("$($appointment.id)" -notmatch '^\d+$') {
            throw "Appointment creation failed"
        }

        $appointments += $appointment.id
    }

    $ids = $appointments -join ","

    Write-Host "8 appointments created during outage: PASSED"

    $opened = $false

    for ($i = 0; $i -lt 90; $i++) {

        $blocked = Query "api-db" "carebridge_user" "carebridge_db" `
            "SELECT COUNT(*) FROM outbox_events WHERE aggregate_id IN ($ids) AND aggregate_type='Appointment' AND event_type='AppointmentCreated' AND last_error LIKE '%CircuitBreakerOpenException%';"

        if ([int]$blocked -gt 0) {
            $opened = $true
            break
        }

        Start-Sleep -Seconds 1
    }

    if (-not $opened) {
        throw "No Circuit Breaker rejection observed"
    }

    Write-Host "Circuit Breaker OPEN: VERIFIED" -ForegroundColor Green

    foreach ($id in $appointments) {

        $pending = @(Query "api-db" "carebridge_user" "carebridge_db" `
            "SELECT id FROM outbox_events WHERE aggregate_id=$id AND aggregate_type='Appointment' AND event_type='AppointmentCreated' AND status='PENDING';")

        if ($pending.Count -ne 1 -or -not $pending[0]) {
            throw "Expected one pending event for appointment $id"
        }

        $events += [PSCustomObject]@{
            AppointmentId = $id
            EventId = [Guid]::Parse($pending[0]).ToString()
        }
    }

    Write-Host "All 8 events safely PENDING: PASSED"
}
finally {
    docker compose -p carebridge-full `
        -f docker-compose.full.yml start rabbitmq

    if ($LASTEXITCODE -ne 0) {
        throw "RabbitMQ restart failed"
    }
}

$eventIds = ($events | ForEach-Object {
    "'$($_.EventId)'"
}) -join ","

$recovered = $false

for ($i = 0; $i -lt 240; $i++) {

    $published = Query "api-db" "carebridge_user" "carebridge_db" `
        "SELECT COUNT(*) FROM outbox_events WHERE id IN ($eventIds) AND status='PUBLISHED' AND published_at IS NOT NULL;"

    $notifications = Query "notification-db" `
        "carebridge_notification_user" "carebridge_notification_db" `
        "SELECT COUNT(DISTINCT event_id) FROM notifications WHERE event_id IN ($eventIds);"

    $audits = Query "audit-db" `
        "carebridge_audit_user" "carebridge_audit_db" `
        "SELECT COUNT(DISTINCT event_id) FROM audit_events WHERE event_id IN ($eventIds);"

    if ($published -eq "8" -and
        $notifications -eq "8" -and
        $audits -eq "8") {

        $recovered = $true
        break
    }

    Start-Sleep -Seconds 2
}

if (-not $recovered) {
    throw "Not all events recovered"
}

foreach ($event in $events) {

    $eventId = $event.EventId
    $id = $event.AppointmentId

    $notification = Query "notification-db" `
        "carebridge_notification_user" "carebridge_notification_db" `
        "SELECT COUNT(*) FROM notifications WHERE event_id='$eventId' AND appointment_id=$id;"

    $audit = Query "audit-db" `
        "carebridge_audit_user" "carebridge_audit_db" `
        "SELECT COUNT(*) FROM audit_events WHERE event_id='$eventId' AND aggregate_id='$id';"

    if ($notification -ne "1" -or $audit -ne "1") {
        throw "Event delivery mismatch: $eventId"
    }
}

Assert-Health 8181 "group/messaging" "UP"

foreach ($port in @(8181, 8182, 8183)) {
    Assert-Health $port "ready" "UP"
    Assert-Health $port "live" "UP"
}

Write-Host "Published events: 8/8"
Write-Host "Notification records: 8/8"
Write-Host "Audit records: 8/8"
Write-Host "Missing events: 0"
Write-Host "Duplicate persisted records: 0"

Write-Host "CIRCUIT BREAKER FAULT INJECTION PASSED" -ForegroundColor Green