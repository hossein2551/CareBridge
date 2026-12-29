param(
    [string]$Filter = ""
)

$ErrorActionPreference = "Stop"

Push-Location $PSScriptRoot

$original = $env:ConnectionStrings__IntegrationDb

try {
    if (-not $original) {
        throw "ConnectionStrings__IntegrationDb is missing"
    }

    $builder = New-Object System.Data.Common.DbConnectionStringBuilder
    $builder.ConnectionString = $original

    foreach ($key in @("Database", "Initial Catalog")) {
        if ($builder.ContainsKey($key)) {
            $builder.Remove($key) | Out-Null
        }
    }

    $builder["Database"] = "carebridge_integration_test_db"

    $env:ConnectionStrings__IntegrationDb = $builder.ConnectionString

    Write-Host "Database: carebridge_integration_test_db"

    $arguments = @(
        "test",
        "CareBridge.Integration.sln",
        "--configuration", "Release",
        "--artifacts-path", "$env:TEMP\carebridge-integration-tests",
        "--logger", "trx;LogFileName=integration-tests.trx"
    )

    if ($Filter) {
        $arguments += @("--filter", $Filter)
    }

    $arguments += @(
        "--",
        "RunConfiguration.MaxCpuCount=1",
        "xUnit.ParallelizeTestCollections=false"
    )

    dotnet @arguments

    if ($LASTEXITCODE -ne 0) {
        throw "Integration tests failed"
    }

    Write-Host "ALL SELECTED TESTS PASSED" -ForegroundColor Green
}
finally {
    $env:ConnectionStrings__IntegrationDb = $original
    Pop-Location
}
