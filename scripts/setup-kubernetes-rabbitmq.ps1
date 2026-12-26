$ErrorActionPreference = "Stop"
Set-Location (Join-Path $PSScriptRoot "..")

$encoded = kubectl -n carebridge get secret carebridge-secrets -o jsonpath='{.data.RABBITMQ_PASSWORD}'

if ($LASTEXITCODE -ne 0 -or -not $encoded) {
    throw "RabbitMQ secret missing"
}

$password = [Convert]::FromBase64String($encoded)

$salt = New-Object byte[] 4
$rng = [Security.Cryptography.RandomNumberGenerator]::Create()
$sha = [Security.Cryptography.SHA256]::Create()

try {
    $rng.GetBytes($salt)
    $hash = $sha.ComputeHash([byte[]]($salt + $password))
    $passwordHash = [Convert]::ToBase64String([byte[]]($salt + $hash))
}
finally {
    $rng.Dispose()
    $sha.Dispose()
}

$definitions = Get-Content infrastructure/rabbitmq/definitions.json -Raw |
    ConvertFrom-Json

$definitions | Add-Member -Force NoteProperty users @(
    @{
        name = "carebridge"
        password_hash = $passwordHash
        hashing_algorithm = "rabbit_password_hashing_sha256"
        tags = @("administrator")
    }
)

$definitions | Add-Member -Force NoteProperty permissions @(
    @{
        user = "carebridge"
        vhost = "/"
        configure = ".*"
        write = ".*"
        read = ".*"
    }
)

$temp = Join-Path ([IO.Path]::GetTempPath()) ([Guid]::NewGuid().ToString())
New-Item -ItemType Directory -Path $temp | Out-Null

try {
    Copy-Item infrastructure/rabbitmq/* $temp -Recurse

    [IO.File]::WriteAllText(
        (Join-Path $temp "definitions.json"),
        ($definitions | ConvertTo-Json -Depth 100)
    )

    kubectl -n carebridge create configmap rabbitmq-config `
        --from-file="$temp" `
        --from-file="kubernetes.conf=infrastructure/kubernetes/base/rabbitmq.conf" `
        --dry-run=client -o yaml | kubectl apply -f -

    if ($LASTEXITCODE -ne 0) {
        throw "RabbitMQ ConfigMap generation failed"
    }

    Write-Host "RABBITMQ BOOTSTRAP CONFIG READY" -ForegroundColor Green
}
finally {
    Remove-Item $temp -Recurse -Force
}
