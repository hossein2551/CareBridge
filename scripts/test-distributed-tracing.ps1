param([switch]$Gateway, [switch]$BrokerOutage, [switch]$Integration)

$curlCommand = if ($env:OS -eq "Windows_NT") { "curl.exe" } else { "curl" }
$ErrorActionPreference = "Stop"

$api = if ($Gateway) {
    "http://localhost:5174/api"
} else {
    "http://localhost:8181/api"
}

Write-Host "API endpoint: $api"
Write-Host "Broker outage enabled: $BrokerOutage"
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
    name = "Tracing Unit $suffix"
    city = "Kalmar"
    organizationCode = "TRACE-$suffix"
}

$patient = Post-Json "patients" @{
    firstName = "Synthetic"
    lastName = "Tracing-$suffix"
    birthYear = 2000
    healthcareUnitId = $unit.id
}

$traceId = [Guid]::NewGuid().ToString("N")
$parentId = [Guid]::NewGuid().ToString("N").Substring(0, 16)

$headers["traceparent"] = "00-$traceId-$parentId-01"

$start = (Get-Date).Date.AddDays(7).AddHours(13)

try {
    if ($BrokerOutage) {
        docker compose -p carebridge-full `
            -f docker-compose.full.yml stop rabbitmq

        if ($LASTEXITCODE -ne 0) {
            throw "RabbitMQ stop failed"
        }

        Assert-Health 8181 "group/messaging" "DOWN"
    }

$appointment = Post-Json "appointments" @{
    patientId = $patient.id
    healthcareUnitId = $unit.id
    appointmentTime = $start.ToString("yyyy-MM-ddTHH:mm:ss")
    appointmentEndTime = $start.AddMinutes(30).ToString("yyyy-MM-ddTHH:mm:ss")
    appointmentTimeZone = "Europe/Stockholm"
}

$id = $appointment.id

if ("$id" -notmatch '^\d+$') {
    throw "Appointment creation failed"
}

$eventId = Query "api-db" "carebridge_user" "carebridge_db" `
    "SELECT id FROM outbox_events WHERE aggregate_id=$id AND aggregate_type='Appointment' AND event_type='AppointmentCreated';"

$eventId = [Guid]::Parse($eventId).ToString()

$stored = Query "api-db" "carebridge_user" "carebridge_db" `
    "SELECT trace_parent FROM outbox_events WHERE id='$eventId';"

if ($stored -notmatch "^00-$traceId-[0-9a-f]{16}-01$") {
    throw "Stored trace context mismatch: $stored"
}

$serverSpanId = $stored.Split("-")[2]

Write-Host "Outbox trace context: VERIFIED"

    if ($BrokerOutage) {

        $retryObserved = $false

        for ($i = 0; $i -lt 90; $i++) {

            $pending = Query "api-db" "carebridge_user" "carebridge_db" `
                "SELECT COUNT(*) FROM outbox_events WHERE id='$eventId' AND status='PENDING' AND retry_count > 0;"

            if ($pending -eq "1") {
                $retryObserved = $true
                break
            }

            Start-Sleep -Seconds 2
        }

        if (-not $retryObserved) {
            throw "No outbox retry observed"
        }

        $storedAfterFailure = Query "api-db" "carebridge_user" "carebridge_db" `
            "SELECT trace_parent FROM outbox_events WHERE id='$eventId';"

        if ($storedAfterFailure -ne $stored) {
            throw "Trace context changed during retry"
        }

        Write-Host "Trace context preserved during outage: PASSED"
    }
}
finally {
    if ($BrokerOutage) {
        docker compose -p carebridge-full `
            -f docker-compose.full.yml start rabbitmq

        if ($LASTEXITCODE -ne 0) {
            throw "RabbitMQ restart failed"
        }
    }
}

function Get-Tag($span, $key) {
    $tag = $span.tags | Where-Object { $_.key -eq $key }
    return $tag.value
}

$verified = $false

for ($i = 0; $i -lt 120; $i++) {

    try {
        $response = Invoke-RestMethod `
            "http://localhost:16686/api/traces/$traceId" `
            -TimeoutSec 5
    }
    catch {
        Start-Sleep -Seconds 2
        continue
    }

    $trace = $response.data | Select-Object -First 1

    if (-not $trace) {
        Start-Sleep -Seconds 2
        continue
    }

    $producer = $trace.spans | Where-Object {
        $_.operationName -eq "appointment.created publish" -and
        (Get-Tag $_ "messaging.message.id") -eq $eventId -and
        (Get-Tag $_ "error.type") -eq $null
    } | Select-Object -First 1

    $consumers = @($trace.spans | Where-Object {
        $_.operationName -eq "appointment.created process" -and
        (Get-Tag $_ "messaging.message.id") -eq $eventId -and
        (Get-Tag $_ "carebridge.delivery.action") -eq "ACKNOWLEDGE"
    })

    if (-not $producer -or $consumers.Count -lt 2) {
        Start-Sleep -Seconds 2
        continue
    }

    $producerService = $trace.processes.PSObject.Properties[
        $producer.processID
    ].Value.serviceName

    if ($producerService -ne "carebridge-api") {
        throw "Unexpected producer service"
    }

    $serverSpan = $trace.spans | Where-Object {
        $_.spanID -eq $serverSpanId
    } | Select-Object -First 1

    if (-not $serverSpan) {
        Start-Sleep -Seconds 2
        continue
    }

    $producerParent = @($producer.references | Where-Object {
        $_.refType -eq "CHILD_OF" -and
        $_.spanID -eq $serverSpanId -and
        $_.traceID -eq $traceId
    })

    if ($producerParent.Count -ne 1) {
        throw "Producer parent relationship mismatch"
    }

    $services = @()

    foreach ($consumer in $consumers) {

        $parent = @($consumer.references | Where-Object {
            $_.refType -eq "CHILD_OF" -and
            $_.spanID -eq $producer.spanID -and
            $_.traceID -eq $traceId
        })

        if ($parent.Count -eq 1) {
            $services += $trace.processes.PSObject.Properties[
                $consumer.processID
            ].Value.serviceName
        }
    }

    if ($Integration) {
        $integrationSpans = @($trace.spans | Where-Object {
            $_.operationName -eq "carebridge.integration process" -and
            $_.traceID -eq $traceId -and
            (Get-Tag $_ "messaging.message.id") -eq $eventId -and
            (Get-Tag $_ "carebridge.delivery.action") -eq "ACKNOWLEDGE" -and
            (Get-Tag $_ "carebridge.processing.result") -eq "Processed" -and
            (Get-Tag $_ "messaging.rabbitmq.destination.routing_key") -eq "appointment.created" -and
            (Get-Tag $_ "error.type") -eq $null -and
            $trace.processes.PSObject.Properties[
                $_.processID
            ].Value.serviceName -eq "carebridge-integration-service"
        })

        foreach ($span in $integrationSpans) {
            $parent = @($span.references | Where-Object {
                $_.refType -eq "CHILD_OF" -and
                $_.spanID -eq $producer.spanID -and
                $_.traceID -eq $traceId
            })

            if ($parent.Count -eq 1) {
                $services += "carebridge-integration-service"
            }
        }

        if ("carebridge-integration-service" -notin $services) {
            Start-Sleep -Seconds 2
            continue
        }
    }

    if ("carebridge-notification-service" -in $services -and
        "carebridge-audit-service" -in $services) {

        $verified = $true
        break
    }

    Start-Sleep -Seconds 2
}

if (-not $verified) {
    throw "Distributed trace verification failed: $traceId"
}

if ($BrokerOutage) {

    $failedProducers = @($trace.spans | Where-Object {
        $_.operationName -eq "appointment.created publish" -and
        (Get-Tag $_ "messaging.message.id") -eq $eventId -and
        (Get-Tag $_ "error.type")
    })

    if ($failedProducers.Count -lt 1) {
        throw "Failed producer span not found"
    }

    Assert-Health 8181 "group/messaging" "UP"
    Assert-Health 8182 "ready" "UP"
    Assert-Health 8183 "ready" "UP"

    Write-Host "Failed publishing attempt traced: PASSED"
    Write-Host "Successful retry in same trace: PASSED"
}

Write-Host "HTTP to Outbox propagation: PASSED"
Write-Host "Outbox to Producer propagation: PASSED"
Write-Host "Producer to Notification propagation: PASSED"
Write-Host "Producer to Audit propagation: PASSED"
Write-Host "Matching event UUID: PASSED"
Write-Host "Trace ID: $traceId"
Write-Host "http://localhost:16686/trace/$traceId"

if ($Integration) {
    Write-Host "Producer to C# Integration propagation: PASSED"
    Write-Host "C# parent span relationship: PASSED"
    Write-Host "Common trace across all four backend services: PASSED"
}

Write-Host "DISTRIBUTED TRACING E2E PASSED" -ForegroundColor Green
