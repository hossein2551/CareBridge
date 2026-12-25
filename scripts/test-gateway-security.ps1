$ErrorActionPreference = "Stop"

$base = "http://localhost:5174"

$checks = [ordered]@{
    "/"                    = 200
    "/gateway/health"      = 200
    "/fhir/metadata"       = 200
    "/api/patients"        = 401
    "/api/appointments"    = 401
    "/api/healthcare-units" = 401
    "/api/audit/events"    = 401
    "/api/notification"    = 404
    "/api/unknown"         = 404
    "/q/metrics"           = 404
    "/q/openapi"           = 404
    "/q/swagger-ui"        = 404
    "/q/health"            = 404
}

$client = [System.Net.Http.HttpClient]::new()
$client.Timeout = [TimeSpan]::FromSeconds(10)

try {
    foreach ($path in $checks.Keys) {
        $response = $client.GetAsync("$base$path").GetAwaiter().GetResult()

        try {
            if ([int]$response.StatusCode -ne $checks[$path]) {
                throw "Unexpected status for $path"
            }

            foreach ($header in @(
                "X-Request-ID",
                "X-Content-Type-Options",
                "X-Frame-Options",
                "Referrer-Policy"
            )) {
                if (-not $response.Headers.Contains($header)) {
                    throw "Missing $header on $path"
                }
            }

            Write-Host "PASSED: $path" -ForegroundColor Green
        }
        finally {
            $response.Dispose()
        }
    }

    $request = [System.Net.Http.HttpRequestMessage]::new(
        [System.Net.Http.HttpMethod]::Post,
        "$base/api/admin/dead-letters/audit/replay"
    )

    $response = $client.SendAsync($request).GetAwaiter().GetResult()

    try {
        if ([int]$response.StatusCode -ne 401) {
            throw "Anonymous DLQ replay was not rejected"
        }
    }
    finally {
        $response.Dispose()
        $request.Dispose()
    }

    Write-Host "Anonymous DLQ replay rejected: PASSED"
}
finally {
    $client.Dispose()
}

Write-Host "ALL GATEWAY SECURITY TESTS PASSED" -ForegroundColor Green