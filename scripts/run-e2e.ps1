param([switch]$Gateway, [switch]$Kubernetes, [switch]$Integration)

$ErrorActionPreference = "Stop"

if ($Kubernetes) {
    $Gateway = $true
}

$api = if ($Gateway) { "http://localhost:5174/api" } else { "http://localhost:8181/api" }
$auditApi = if ($Gateway) { "http://localhost:5174/api/audit/events" } else { "http://localhost:8183/api/audit/events" }
$suffix = [Guid]::NewGuid().ToString("N").Substring(0, 10)

$e2eClientSecret = if ($Kubernetes) {
    $env:KUBE_E2E_CLIENT_SECRET
} else {
    $env:FULL_E2E_CLIENT_SECRET
}

if (-not $e2eClientSecret) {
    throw "FULL_E2E_CLIENT_SECRET is required"
}

$token = (Invoke-RestMethod `
    -Method Post `
    -Uri "http://localhost:8280/realms/carebridge/protocol/openid-connect/token" `
    -Body @{
        grant_type = "client_credentials"
        client_id = "carebridge-e2e"
        client_secret = $e2eClientSecret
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
    if ($Kubernetes) {
        $result = kubectl -n carebridge exec "${service}-0" -- psql -U $user -d $db -X -A -t -v ON_ERROR_STOP=1 -c $sql
    }
    else {
        $result = docker compose -p carebridge-full -f docker-compose.full.yml exec -T $service psql -U $user -d $db -X -A -t -v ON_ERROR_STOP=1 -c $sql
    }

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

$start = (Get-Date).Date.AddDays(7).AddHours(10)
$end = $start.AddMinutes(30)

$appointment = Post-Json "appointments" @{
    patientId = $patient.id
    healthcareUnitId = $unit.id
    appointmentTime = $start.ToString("yyyy-MM-ddTHH:mm:ss")
    appointmentEndTime = $end.ToString("yyyy-MM-ddTHH:mm:ss")
    appointmentTimeZone = "Europe/Stockholm"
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

$fhir = if ($Gateway) { "http://localhost:5174/fhir" } else { "http://localhost:8181/fhir" }

$fhirHeaders = @{
    Authorization = "Bearer $token"
    Accept = "application/fhir+json"
}

$fhirPatient = Invoke-RestMethod `
    -Uri "$fhir/Patient/$($patient.id)" `
    -Headers $fhirHeaders

if ($fhirPatient.resourceType -ne "Patient" -or
    $fhirPatient.id -ne "$($patient.id)" -or
    $fhirPatient.name[0].family -ne "Patient-$suffix" -or
    $fhirPatient.name[0].given[0] -ne "Synthetic" -or
    $fhirPatient.birthDate -ne "2000" -or
    $fhirPatient.managingOrganization.reference -ne "Organization/$($unit.id)") {
    throw "FHIR Patient verification failed"
}

Write-Host "FHIR Patient: PASSED"

$fhirOrganization = Invoke-RestMethod `
    -Uri "$fhir/Organization/$($unit.id)" `
    -Headers $fhirHeaders

if ($fhirOrganization.resourceType -ne "Organization" -or
    $fhirOrganization.id -ne "$($unit.id)" -or
    $fhirOrganization.name -ne "E2E Unit $suffix" -or
    $fhirOrganization.identifier[0].value -ne "E2E-$suffix" -or
    $fhirOrganization.address[0].city -ne "Kalmar") {
    throw "FHIR Organization verification failed"
}

Write-Host "FHIR Organization: PASSED"

$fhirAppointment = Invoke-RestMethod `
    -Uri "$fhir/Appointment/$id" `
    -Headers $fhirHeaders

try {
    $zone = [TimeZoneInfo]::FindSystemTimeZoneById("Europe/Stockholm")
}
catch {
    $zone = [TimeZoneInfo]::FindSystemTimeZoneById("W. Europe Standard Time")
}

$expectedStart = [TimeZoneInfo]::ConvertTimeToUtc(
    [DateTime]::SpecifyKind($start, [DateTimeKind]::Unspecified),
    $zone
)

$expectedEnd = [TimeZoneInfo]::ConvertTimeToUtc(
    [DateTime]::SpecifyKind($end, [DateTimeKind]::Unspecified),
    $zone
)

if ($fhirAppointment.resourceType -ne "Appointment" -or
    $fhirAppointment.id -ne "$id" -or
    $fhirAppointment.status -ne "booked" -or
    $fhirAppointment.participant[0].actor.reference -ne "Patient/$($patient.id)" -or
    $fhirAppointment.supportingInformation[0].reference -ne "Organization/$($unit.id)" -or
    ([DateTimeOffset]$fhirAppointment.start).UtcDateTime -ne $expectedStart -or
    ([DateTimeOffset]$fhirAppointment.end).UtcDateTime -ne $expectedEnd) {
    throw "FHIR Appointment verification failed"
}

Write-Host "FHIR Appointment and UTC conversion: PASSED"

$metadata = Invoke-RestMethod `
    -Uri "$fhir/metadata" `
    -Headers @{ Accept = "application/fhir+json" }

if ($metadata.resourceType -ne "CapabilityStatement" -or
    $metadata.fhirVersion -ne "4.0.1" -or
    $metadata.kind -ne "capability" -or
    $metadata.rest[0].mode -ne "server") {
    throw "FHIR CapabilityStatement verification failed"
}

foreach ($type in @("Patient", "Organization", "Appointment")) {

    $resource = @(
        $metadata.rest[0].resource |
        Where-Object { $_.type -eq $type }
    )

    if ($resource.Count -ne 1 -or
        $resource[0].interaction.code -notcontains "read") {
        throw "FHIR metadata missing read capability: $type"
    }
}

Write-Host "FHIR CapabilityStatement: PASSED"

foreach ($resourcePath in @(
    "Patient/$($patient.id)",
    "Organization/$($unit.id)",
    "Appointment/$id"
)) {
    try {
        Invoke-RestMethod -Uri "$fhir/$resourcePath" | Out-Null
        throw "Anonymous FHIR request unexpectedly succeeded"
    }
    catch {
        if (-not $_.Exception.Response -or
            [int]$_.Exception.Response.StatusCode -ne 401) {
            throw
        }
    }
}

Write-Host "FHIR anonymous access rejected: PASSED"
Write-Host "ALL FHIR E2E TESTS PASSED" -ForegroundColor Green

if ($Integration) {
    $integrationApi = if ($Gateway) {
        "http://localhost:5174/api/integrations"
    } else {
        "http://localhost:8184/api/integrations"
    }

    if ("$audit" -notmatch '^[0-9a-fA-F-]{36}$') {
        throw "Invalid distributed event ID"
    }

    $sql = @"
SELECT json_build_object(
    'eventId', "EventId",
    'eventType', "EventType",
    'sourceService', "SourceService",
    'status', "Status",
    'transformed', "TransformedPayload"
)
FROM integration_events
WHERE "EventId" = '$audit';
"@

    $integrationPassed = $false

$composeEnvArgs = @()

if (Test-Path -LiteralPath ".env.full.local") {
    $composeEnvArgs = @("--env-file", ".env.full.local")
}

    for ($i = 0; $i -lt 60; $i++) {
        if ($Kubernetes) {
            $rows = @($sql | kubectl -n carebridge exec -i integration-db-0 -- psql -U carebridge_integration_user -d carebridge_integration_db -X -A -t -v ON_ERROR_STOP=1)
        }
        else {
            $rows = @($sql | docker compose @composeEnvArgs -p carebridge-full -f docker-compose.full.yml exec -T integration-db psql -U carebridge_integration_user -d carebridge_integration_db -X -A -t -v ON_ERROR_STOP=1)
        }

        if ($LASTEXITCODE -ne 0) {
            throw "Integration database query failed"
        }

        $rows = @($rows | Where-Object { $_.Trim() })

        if ($rows.Count -gt 1) {
            throw "Duplicate integration records detected"
        }

        if ($rows.Count -eq 1) {
            $record = $rows[0] | ConvertFrom-Json

            if ($record.status -eq "Processed") {
                $integrationPassed = $true
                break
            }
        }

        Start-Sleep -Seconds 2
    }

    if (-not $integrationPassed) {
        throw "Java to C# event delivery failed"
    }

    if ($record.eventId -ne $audit -or
        $record.eventId -ne $notification -or
        $record.eventType -ne "AppointmentCreated" -or
        $record.sourceService -ne "carebridge-api") {
        throw "Distributed event identity mismatch"
    }

    Write-Host "Same event ID across all three consumers: PASSED"

    $transformed = $record.transformed

    $profile = "https://carebridge.example/fhir/StructureDefinition/carebridge-appointment"

    if ($transformed.resourceType -ne "Appointment" -or
        $transformed.id -ne "$id" -or
        $transformed.status -ne "booked" -or
        @($transformed.meta.profile).Count -ne 1 -or
        $transformed.meta.profile[0] -ne $profile -or
        @($transformed.participant).Count -ne 1 -or
        $transformed.participant[0].actor.reference -ne "Patient/$($patient.id)" -or
        $transformed.participant[0].status -ne "needs-action" -or
        @($transformed.supportingInformation).Count -ne 1 -or
        $transformed.supportingInformation[0].reference -ne "Organization/$($unit.id)" -or
        ([DateTimeOffset]$transformed.start).UtcDateTime -ne $expectedStart -or
        ([DateTimeOffset]$transformed.end).UtcDateTime -ne $expectedEnd) {
        throw "C# FHIR Appointment transformation verification failed"
    }

    if ($transformed.resourceType -ne $fhirAppointment.resourceType -or
        $transformed.id -ne $fhirAppointment.id -or
        $transformed.status -ne $fhirAppointment.status -or
        $transformed.meta.profile[0] -ne $fhirAppointment.meta.profile[0] -or
        $transformed.participant[0].actor.reference -ne $fhirAppointment.participant[0].actor.reference -or
        $transformed.participant[0].status -ne $fhirAppointment.participant[0].status -or
        $transformed.supportingInformation[0].reference -ne $fhirAppointment.supportingInformation[0].reference -or
        ([DateTimeOffset]$transformed.start).UtcDateTime -ne ([DateTimeOffset]$fhirAppointment.start).UtcDateTime -or
        ([DateTimeOffset]$transformed.end).UtcDateTime -ne ([DateTimeOffset]$fhirAppointment.end).UtcDateTime) {
        throw "Java/C# FHIR interoperability verification failed"
    }

    Write-Host "Java/C# FHIR R4 interoperability: PASSED"

    Write-Host "C# event transformation: PASSED"
    Write-Host "Exactly one integration record: PASSED"

    $integrationEvent = Invoke-RestMethod `
        -Uri "$integrationApi/$audit" `
        -Headers $headers

    if ($integrationEvent.eventId -ne $audit -or
        $integrationEvent.status -ne "Processed" -or
        $integrationEvent.eventType -ne "AppointmentCreated" -or
        $integrationEvent.sourceService -ne "carebridge-api" -or
        -not $integrationEvent.processedAt) {
        throw "Integration REST verification failed"
    }

    Write-Host "Integration REST API: PASSED"

    try {
        Invoke-RestMethod -Uri "$integrationApi/$audit" | Out-Null
        throw "Anonymous integration request unexpectedly succeeded"
    }
    catch {
        if (-not $_.Exception.Response -or
            [int]$_.Exception.Response.StatusCode -ne 401) {
            throw
        }
    }

    Write-Host "Integration anonymous access rejected: PASSED"
    Write-Host "JAVA TO C# DISTRIBUTED E2E PASSED" -ForegroundColor Green
}

Write-Host "ALL AUTHENTICATED E2E TESTS PASSED" -ForegroundColor Green
