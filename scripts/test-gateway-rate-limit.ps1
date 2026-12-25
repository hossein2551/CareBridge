$ErrorActionPreference = "Stop"

Add-Type -AssemblyName System.Net.Http

$base = "http://localhost:5174"
$client = [System.Net.Http.HttpClient]::new()
$client.Timeout = [TimeSpan]::FromSeconds(30)

try {
    Start-Sleep -Seconds 3

    $requests = @(
        for ($i = 0; $i -lt 200; $i++) {
            $client.GetAsync("$base/fhir/metadata")
        }
    )

    $results = @(
        foreach ($request in $requests) {
            $response = $request.GetAwaiter().GetResult()
            try {
                [int]$response.StatusCode
            }
            finally {
                $response.Dispose()
            }
        }
    )

    $accepted = @($results | Where-Object { $_ -eq 200 }).Count
    $limited = @($results | Where-Object { $_ -eq 429 }).Count
    $unexpected = @($results | Where-Object { $_ -notin @(200, 429) }).Count

    Write-Host "Successful requests: $accepted"
    Write-Host "Rate-limited requests: $limited"
    Write-Host "Unexpected responses: $unexpected"

    if ($accepted -eq 0 -or $limited -eq 0 -or $unexpected -ne 0) {
        throw "Rate limiting verification failed"
    }

    Start-Sleep -Seconds 3

    $response = $client.GetAsync("$base/fhir/metadata").GetAwaiter().GetResult()

    try {
        if ([int]$response.StatusCode -ne 200) {
            throw "Gateway did not recover after traffic burst"
        }
    }
    finally {
        $response.Dispose()
    }

    Write-Host "Gateway recovery: PASSED" -ForegroundColor Green
    Write-Host "ALL RATE LIMITING TESTS PASSED" -ForegroundColor Green
}
finally {
    $client.Dispose()
}