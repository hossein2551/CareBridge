$ErrorActionPreference = "Stop"
Set-Location (Join-Path $PSScriptRoot "..")

function Invoke-Kube {
    & kubectl @args
    if ($LASTEXITCODE -ne 0) {
        throw "kubectl failed: $($args -join ' ')"
    }
}

$base = "infrastructure/kubernetes/base"

Invoke-Kube apply -f "$base/namespace.yaml"

$existing = Invoke-Kube -n carebridge get secret carebridge-secrets --ignore-not-found -o name

if (-not $existing) {
    $data = @{}
    $rng = [Security.Cryptography.RandomNumberGenerator]::Create()

    try {
        foreach ($key in @(
            "API_DB_PASSWORD",
            "NOTIFICATION_DB_PASSWORD",
            "AUDIT_DB_PASSWORD",
            "INTEGRATION_DB_PASSWORD",
            "RABBITMQ_PASSWORD",
            "KEYCLOAK_ADMIN_PASSWORD"
        )) {
            $bytes = New-Object byte[] 32
            $rng.GetBytes($bytes)
            $password = [BitConverter]::ToString($bytes).Replace("-", "").ToLower()
            $data[$key] = $password
        }

        $secret = @{
            apiVersion = "v1"
            kind = "Secret"
            metadata = @{
                name = "carebridge-secrets"
                namespace = "carebridge"
            }
            type = "Opaque"
            stringData = $data
        }

        $secret | ConvertTo-Json -Depth 10 | kubectl create -f -

        if ($LASTEXITCODE -ne 0) {
            throw "Secret creation failed"
        }
    }
    finally {
        $rng.Dispose()
    }
}

# Add the integration database password to existing installations.
$secret = Invoke-Kube -n carebridge get secret carebridge-secrets -o json |
    ConvertFrom-Json

if (-not $secret.data.INTEGRATION_DB_PASSWORD) {

    $existingPvc = Invoke-Kube -n carebridge get pvc `
        data-integration-db-0 --ignore-not-found -o name

    if ($existingPvc) {
        throw "Integration PVC exists but its database password is missing"
    }

    $rng = [Security.Cryptography.RandomNumberGenerator]::Create()

    try {
        $bytes = New-Object byte[] 32
        $rng.GetBytes($bytes)

        $password = [BitConverter]::ToString($bytes).
            Replace("-", "").ToLower()

        $encoded = [Convert]::ToBase64String(
            [Text.Encoding]::UTF8.GetBytes($password)
        )

        $patch = @{
            data = @{
                INTEGRATION_DB_PASSWORD = $encoded
            }
        }

        $patchFile = [IO.Path]::GetTempFileName()

        try {
            [IO.File]::WriteAllText(
                $patchFile,
                ($patch | ConvertTo-Json -Compress),
                [Text.UTF8Encoding]::new($false)
            )

            Invoke-Kube -n carebridge patch secret carebridge-secrets `
                --type merge --patch-file $patchFile
        }
        finally {
            Remove-Item $patchFile -Force
        }
    }
    finally {
        $rng.Dispose()
    }
}

& "$PSScriptRoot/setup-kubernetes-rabbitmq.ps1"

kubectl -n carebridge create configmap keycloak-realm `
    --from-file=infrastructure/keycloak/carebridge-realm.json `
    --dry-run=client -o yaml | kubectl apply -f -

if ($LASTEXITCODE -ne 0) {
    throw "Keycloak ConfigMap failed"
}

& "$PSScriptRoot/setup-kubernetes-nginx.ps1"

Invoke-Kube apply -f "$base/configmaps.yaml"
Invoke-Kube apply -f "$base/postgresql.yaml"
Invoke-Kube apply -f "$base/rabbitmq.yaml"
Invoke-Kube apply -f "$base/keycloak.yaml"

foreach ($name in @(
    "api-db",
    "notification-db",
    "audit-db",
    "integration-db",
    "rabbitmq",
    "keycloak"
)) {
    Invoke-Kube -n carebridge rollout status "statefulset/$name" --timeout=600s
}

& "$PSScriptRoot/setup-kubernetes-integration-auth.ps1"

Invoke-Kube apply -f "$base/backend.yaml"
Invoke-Kube apply -f "$base/web.yaml"

foreach ($name in @("api", "notification", "audit", "integration", "web")) {
    Invoke-Kube -n carebridge rollout status "deployment/$name" --timeout=600s
}

Invoke-Kube -n carebridge get pods

Write-Host "CAREBRIDGE KUBERNETES READY" -ForegroundColor Green
