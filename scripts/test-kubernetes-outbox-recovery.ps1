$curlCommand = if ($env:OS -eq "Windows_NT") { "curl.exe" } else { "curl" }
$ErrorActionPreference = "Stop"

$api = "http://localhost:5174/api"
$suffix = [Guid]::NewGuid().ToString("N").Substring(0, 10)

if (-not $env:KUBE_E2E_CLIENT_SECRET) {
    throw "E2E client secret missing"
}

$token = (Invoke-RestMethod -Method Post `
    -Uri "http://localhost:8280/realms/carebridge/protocol/openid-connect/token" `
    -Body @{
        grant_type = "client_credentials"
        client_id = "carebridge-e2e"
        client_secret = $env:KUBE_E2E_CLIENT_SECRET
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
    $result = $sql | kubectl -n carebridge exec -i "${service}-0" "--" `
        psql -U $user -d $db -X -A -t `
        -v ON_ERROR_STOP=1

    if ($LASTEXITCODE -ne 0) {
        throw "Database query failed: $service"
    }

    return $result
}

function Assert-Health($port, $endpoint, $expected) {
    $service = switch ($port) {
        8181 { "api" }
        8182 { "notification" }
        8183 { "audit" }
    }

    $internalPort = $port - 101
    $url = "http://127.0.0.1:$internalPort/q/health/$endpoint"

    for ($i = 0; $i -lt 90; $i++) {
        $raw = kubectl -n carebridge exec "deployment/$service" -- curl -s --max-time 5 $url

        if ($LASTEXITCODE -eq 0 -and $raw) {
            try {
                $result = ($raw -join "") | ConvertFrom-Json
                if ($result.status -eq $expected) {
                    Write-Host "$service/$endpoint`: $expected VERIFIED"
                    return
                }
            }
            catch {}
        }

        Start-Sleep -Seconds 2
    }

    throw "Expected $expected for $service/$endpoint"
}
function Assert-IntegrationReady([bool]$expected) {
    for ($i = 0; $i -lt 90; $i++) {
        $raw = kubectl -n carebridge get deployment integration -o json

        if ($LASTEXITCODE -ne 0) {
            throw "Integration deployment lookup failed"
        }

        $deployment = $raw | ConvertFrom-Json
        $ready = [int]$deployment.status.readyReplicas -eq 1

        if ($ready -eq $expected) {
            Write-Host "Integration readiness $expected`: VERIFIED"
            return
        }

        Start-Sleep -Seconds 2
    }

    throw "Expected integration readiness: $expected"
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
    kubectl -n carebridge scale statefulset/rabbitmq --replicas=0

    if ($LASTEXITCODE -ne 0) {
        throw "RabbitMQ stop failed"
    }

    Assert-Health 8181 "group/messaging" "DOWN"
    Assert-Health 8181 "ready" "UP"
    Assert-Health 8182 "ready" "DOWN"
    Assert-Health 8183 "ready" "DOWN"
    Assert-IntegrationReady $false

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

    $integrationBefore = Query "integration-db" `
        "carebridge_integration_user" "carebridge_integration_db" `
        ('SELECT COUNT(*) FROM integration_events WHERE "EventId" = ''{0}'';' -f $eventId)

    if ($integrationBefore -ne "0") {
        throw "Integration event unexpectedly processed during outage"
    }

    Write-Host "Integration event absent during outage: PASSED"
}
finally {
    kubectl -n carebridge scale statefulset/rabbitmq --replicas=1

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

    $integrationSql = @"
SELECT COUNT(*)
FROM integration_events
WHERE "EventId" = '$eventId'
AND "EventType" = 'AppointmentCreated'
AND "SourceService" = 'carebridge-api'
AND "Status" = 'Processed'
AND "ProcessedAt" IS NOT NULL
AND "TransformedPayload"->>'resourceType' = 'Appointment'
AND "TransformedPayload"->>'id' = '$id'
AND "TransformedPayload"->>'status' = 'booked'
AND "TransformedPayload"->'meta'->'profile' ? 'https://carebridge.example/fhir/StructureDefinition/carebridge-appointment'
AND "TransformedPayload"#>>'{participant,0,actor,reference}' = 'Patient/$($patient.id)'
AND "TransformedPayload"#>>'{participant,0,status}' = 'needs-action'
AND "TransformedPayload"#>>'{supportingInformation,0,reference}' = 'Organization/$($unit.id)'
AND ("TransformedPayload"->>'start')::timestamptz = ('$($start.ToString("yyyy-MM-ddTHH:mm:ss"))'::timestamp AT TIME ZONE 'Europe/Stockholm')
AND ("TransformedPayload"->>'end')::timestamptz = ('$($end.ToString("yyyy-MM-ddTHH:mm:ss"))'::timestamp AT TIME ZONE 'Europe/Stockholm');
"@

    $integration = Query "integration-db" `
        "carebridge_integration_user" "carebridge_integration_db" `
        $integrationSql

    $integrationTotal = Query "integration-db" `
        "carebridge_integration_user" "carebridge_integration_db" `
        ('SELECT COUNT(*) FROM integration_events WHERE "EventId" = ''{0}'';' -f $eventId)

    if ($integration -eq "1" -and
        $integrationTotal -eq "1" -and
        $published -eq "1" -and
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
Write-Host "C# Integration delivery: PASSED"
Write-Host "C# Integration transformation: PASSED"
Write-Host "Exactly one integration record: PASSED"
Write-Host "Matching event UUID: PASSED"

Assert-Health 8181 "group/messaging" "UP"

foreach ($port in @(8181, 8182, 8183)) {
    Assert-Health $port "ready" "UP"
    Assert-Health $port "live" "UP"
}

Assert-IntegrationReady $true

$integrationResponse = Invoke-RestMethod `
    -Uri "$api/integrations/$eventId" `
    -Headers $headers

if ($integrationResponse.eventId -ne $eventId -or
    $integrationResponse.status -ne "Processed" -or
    -not $integrationResponse.processedAt) {
    throw "Integration REST recovery verification failed"
}

Write-Host "Integration REST recovery: PASSED"
Write-Host "ALL JAVA AND C# OUTBOX AND HEALTH RECOVERY TESTS PASSED" -ForegroundColor Green
