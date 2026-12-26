param(
    [Parameter(Mandatory)]
    [string]$VaultName,

    [switch]$Apply
)

$ErrorActionPreference = "Stop"

$secretNames = @(
    "postgres-admin-password",
    "api-db-password",
    "notification-db-password",
    "audit-db-password",
    "keycloak-db-password",
    "rabbitmq-password",
    "keycloak-admin-password"
)

if (-not $Apply) {
    Write-Host "DRY RUN: No Azure changes will be made."

    foreach ($name in $secretNames) {
        Write-Host "PLANNED SECRET: $name"
    }

    return
}

function New-SecurePassword {
    $bytes = New-Object byte[] 32
    $rng = [Security.Cryptography.RandomNumberGenerator]::Create()

    try {
        $rng.GetBytes($bytes)
        return ([BitConverter]::ToString($bytes).Replace("-", "") + "Aa1!")
    }
    finally {
        $rng.Dispose()
    }
}

$existing = az keyvault secret list `
    --vault-name $VaultName `
    --query "[].name" -o tsv

if ($LASTEXITCODE -ne 0) {
    throw "Unable to read existing Key Vault secrets"
}

if ($existing -contains "postgres-admin-password") {
    $storedPassword = az keyvault secret show `
        --vault-name $VaultName `
        --name "postgres-admin-password" `
        --query value -o tsv

    if ($LASTEXITCODE -ne 0 -or -not $storedPassword) {
        throw "Unable to retrieve PostgreSQL administrator secret"
    }

    try {
        if (-not [string]::Equals(
            $storedPassword,
            $env:AZURE_POSTGRES_ADMIN_PASSWORD,
            [StringComparison]::Ordinal
        )) {
            throw "PostgreSQL administrator password mismatch. Deployment aborted."
        }
    }
    finally {
        Remove-Variable storedPassword -ErrorAction SilentlyContinue
    }
}

foreach ($name in $secretNames) {
    if ($existing -contains $name) {
        Write-Host "REUSED: $name" -ForegroundColor Cyan
        continue
    }

    if ($name -eq "postgres-admin-password") {
        $password = $env:AZURE_POSTGRES_ADMIN_PASSWORD

        if ([string]::IsNullOrWhiteSpace($password)) {
            throw "PostgreSQL administrator password is required"
        }
    }
    else {
        $password = New-SecurePassword
    }

    try {
        $token = az account get-access-token `
            --resource https://vault.azure.net `
            --query accessToken -o tsv

        if ($LASTEXITCODE -ne 0 -or -not $token) {
            throw "Key Vault authentication failed"
        }

        try {
            $uri = "https://${VaultName}.vault.azure.net/secrets/${name}?api-version=7.4"

            $body = @{
                value = $password
            } | ConvertTo-Json -Compress

            Invoke-RestMethod `
                -Method Put `
                -Uri $uri `
                -Headers @{ Authorization = "Bearer $token" } `
                -ContentType "application/json" `
                -Body $body `
                -ErrorAction Stop | Out-Null
        }
        finally {
            Remove-Variable token, body -ErrorAction SilentlyContinue
        }

        Write-Host "CREATED: $name" -ForegroundColor Green
    }
    finally {
        Remove-Variable password -ErrorAction SilentlyContinue
    }
}

Write-Host "KEY VAULT INITIALIZATION COMPLETED"
