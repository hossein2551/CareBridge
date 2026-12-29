$ErrorActionPreference = "Stop"
Set-Location (Join-Path $PSScriptRoot "..")

$dns = kubectl -n kube-system get service kube-dns -o jsonpath='{.spec.clusterIP}'

if ($LASTEXITCODE -ne 0 -or -not $dns) {
    throw "Kubernetes DNS service not found"
}

$config = Get-Content "carebridge-web/nginx.conf" -Raw

if (-not $config.Contains("127.0.0.11")) {
    throw "Original Nginx resolver not found"
}

$config = $config.Replace("127.0.0.11", $dns).
    Replace("http://api:8080", "http://api.carebridge.svc.cluster.local:8080").
    Replace("http://audit:8082", "http://audit.carebridge.svc.cluster.local:8082").
    Replace("http://integration:8083", "http://integration.carebridge.svc.cluster.local:8083")

$file = [IO.Path]::GetTempFileName()

try {
    [IO.File]::WriteAllText($file, $config)

    kubectl -n carebridge create configmap carebridge-nginx-config --from-file="default.conf=$file" --dry-run=client -o yaml | kubectl apply -f -

    if ($LASTEXITCODE -ne 0) {
        throw "Nginx ConfigMap creation failed"
    }

    Write-Host "KUBERNETES NGINX CONFIG READY" -ForegroundColor Green
}
finally {
    Remove-Item $file -Force
}
