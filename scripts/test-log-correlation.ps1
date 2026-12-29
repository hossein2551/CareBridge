$ErrorActionPreference = "Stop"

$since = [DateTime]::UtcNow.ToString("yyyy-MM-ddTHH:mm:ssZ")

$output = & "$PSScriptRoot/test-distributed-tracing.ps1" `
    -Gateway -BrokerOutage -Integration 6>&1

$output | ForEach-Object { Write-Host $_ }

$match = [regex]::Match(
    ($output -join "`n"),
    'Trace ID:\s*([0-9a-f]{32})'
)

if (-not $match.Success) {
    throw "Trace ID not found"
}

$traceId = $match.Groups[1].Value

$response = Invoke-RestMethod `
    "http://localhost:16686/api/traces/$traceId"

$trace = $response.data | Select-Object -First 1

foreach ($service in @("api", "notification", "audit")) {

    $expectedService = switch ($service) {
        "api" { "carebridge-api" }
        "notification" { "carebridge-notification-service" }
        "audit" { "carebridge-audit-service" }
    }

    $validSpans = @($trace.spans | Where-Object {
        $trace.processes.PSObject.Properties[
            $_.processID
        ].Value.serviceName -eq $expectedService
    } | ForEach-Object { $_.spanID })

    $records = @(
        docker compose -p carebridge-full `
            -f docker-compose.full.yml `
            -f docker-compose.tracing.yml `
            logs --no-color --no-log-prefix --since $since $service |
            ForEach-Object {
                try {
                    $_ | ConvertFrom-Json -ErrorAction Stop
                }
                catch {}
            }
    )

    $matched = @($records | Where-Object {
        $_.message -eq "CareBridge messaging span started" -and
        $_.mdc.traceId -eq $traceId -and
        $_.mdc.spanId -in $validSpans
    })

    if ($matched.Count -eq 0) {
        throw "Log correlation failed: $service"
    }

    Write-Host "$service CORRELATION PASSED ($($matched.Count) records)" `
        -ForegroundColor Green
}

$integrationSpans = @($trace.spans | Where-Object {
    $_.operationName -eq "carebridge.integration process" -and
    $trace.processes.PSObject.Properties[
        $_.processID
    ].Value.serviceName -eq "carebridge-integration-service" -and
    @($_.tags | Where-Object {
        $_.key -eq "carebridge.delivery.action" -and
        $_.value -eq "ACKNOWLEDGE"
    }).Count -gt 0
})

$composeEnvArgs = @()

if (Test-Path -LiteralPath ".env.full.local") {
    $composeEnvArgs = @("--env-file", ".env.full.local")
}

$integrationRecords = @(
    docker compose @composeEnvArgs `
        -p carebridge-full `
        -f docker-compose.full.yml `
        -f docker-compose.tracing.yml `
        logs --no-color --no-log-prefix --since $since integration |
        ForEach-Object {
            try {
                $_ | ConvertFrom-Json -ErrorAction Stop
            }
            catch {}
        }
)

$integrationMatches = @(
    foreach ($span in $integrationSpans) {

        $eventId = ($span.tags | Where-Object {
            $_.key -eq "messaging.message.id"
        } | Select-Object -First 1).value

        if (-not $eventId) {
            continue
        }

        foreach ($record in $integrationRecords) {

            if ($record.State.EventId -ne $eventId -or
                $record.State.Result -ne "Processed") {
                continue
            }

            foreach ($scope in @($record.Scopes)) {
                if ($scope.TraceId -eq $traceId -and
                    $scope.SpanId -eq $span.spanID) {
                    $record
                    break
                }
            }
        }
    }
)

if ($integrationMatches.Count -eq 0) {
    throw "Log correlation failed: integration"
}

Write-Host "integration CORRELATION PASSED ($($integrationMatches.Count) records)" `
    -ForegroundColor Green

Write-Host "CROSS-LANGUAGE EVENT ID, TRACE ID AND SPAN ID VERIFIED" `
    -ForegroundColor Green

Write-Host "STRUCTURED LOG CORRELATION VERIFIED" `
    -ForegroundColor Green
