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
    name = "Recovery Unit $suffix"
    city = "Kalmar"
    organizationCode = "REC-$suffix"
}

$patient = Post-Json "patients" @{
    firstName = "Synthetic"
    lastName = "Recovery-$suffix"
    birthYear = 2000
    healthcareUnitId = $unit.id
}

$start = (Get-Date).Date.AddDays(7).AddHours(11)
$end = $start.AddMinutes(30)

try {
    docker compose -p carebridge-full `
        -f docker-compose.full.yml stop rabbitmq

    if ($LASTEXITCODE -ne 0) {
        throw "RabbitMQ stop failed"
    }

    Assert-Health 8181 "group/messaging" "DOWN"
    Assert-Health 8181 "ready" "UP"
    Assert-Health 8182 "ready" "DOWN"
    Assert-Health 8183 "ready" "DOWN"

    foreach ($port in @(8181, 8182, 8183)) {
        Assert-Health $port "live" "UP"
    }

    $appointment = Post-Json "appointments" @{
        patientId = $patient.id
        healthcareUnitId = $unit.id
        appointmentTime = $start.ToString("yyyy-MM-ddTHH:mm:ss")
        appointmentEndTime = $end.ToString("yyyy-MM-ddTHH:mm:ss")
        appointmentTimeZone = "Europe/Stockholm"
    }

    $id = $appointment.id

    if (-not $id -or "$id" -notmatch '^\d+$') {
        throw "Appointment creation failed"
    }

    Write-Host "Appointment created during outage: PASSED"

    $pending = @(Query "api-db" "carebridge_user" "carebridge_db" `
        "SELECT id FROM outbox_events WHERE aggregate_id=$id AND aggregate_type='Appointment' AND event_type='AppointmentCreated' AND status='PENDING';")

    if ($pending.Count -ne 1 -or -not $pending[0]) {
        throw "Expected exactly one pending outbox event"
    }

    $eventId = [Guid]::Parse($pending[0]).ToString()

    Write-Host "Transactional Outbox PENDING: PASSED"
}
finally {
    docker compose -p carebridge-full `
        -f docker-compose.full.yml start rabbitmq

    if ($LASTEXITCODE -ne 0) {
        throw "RabbitMQ restart failed"
    }
}

$passed = $false

for ($i = 0; $i -lt 180; $i++) {

    $published = Query "api-db" "carebridge_user" "carebridge_db" `
        "SELECT COUNT(*) FROM outbox_events WHERE id='$eventId' AND status='PUBLISHED' AND published_at IS NOT NULL;"

    $notification = Query "notification-db" `
        "carebridge_notification_user" "carebridge_notification_db" `
        "SELECT COUNT(*) FROM notifications WHERE event_id='$eventId' AND appointment_id=$id;"

    $audit = Query "audit-db" `
        "carebridge_audit_user" "carebridge_audit_db" `
        "SELECT COUNT(*) FROM audit_events WHERE event_id='$eventId' AND aggregate_id='$id';"

    if ($published -eq "1" -and
        $notification -eq "1" -and
        $audit -eq "1") {

        $passed = $true
        break
    }

    Start-Sleep -Seconds 2
}

if (-not $passed) {
    throw "Outbox recovery verification failed"
}

Write-Host "Outbox PUBLISHED: PASSED"
Write-Host "Notification delivery: PASSED"
Write-Host "Audit delivery: PASSED"
Write-Host "Matching event UUID: PASSED"

Assert-Health 8181 "group/messaging" "UP"

foreach ($port in @(8181, 8182, 8183)) {
    Assert-Health $port "ready" "UP"
    Assert-Health $port "live" "UP"
}

Write-Host "ALL OUTBOX AND HEALTH RECOVERY TESTS PASSED" -ForegroundColor Green
