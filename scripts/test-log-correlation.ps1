$ErrorActionPreference = "Stop"

$since = [DateTime]::UtcNow.ToString("yyyy-MM-ddTHH:mm:ssZ")

$output = & "$PSScriptRoot/test-distributed-tracing.ps1" `
    -Gateway -BrokerOutage 6>&1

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

Write-Host "STRUCTURED LOG CORRELATION VERIFIED" `
    -ForegroundColor Green