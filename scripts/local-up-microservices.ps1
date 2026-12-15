$ErrorActionPreference = 'Stop'

$repoRoot = Split-Path -Parent $PSScriptRoot
$envFile = Join-Path $repoRoot '.env.local'
$composeFile = Join-Path $repoRoot 'docker-compose.local.yml'

if (-not (Test-Path -LiteralPath $envFile -PathType Leaf)) {
    throw 'Missing .env.local. Run scripts/local-up.ps1 first and configure local credentials.'
}

& docker compose -f $composeFile --env-file $envFile --profile microservices up -d --build identity-tenant store-config
if ($LASTEXITCODE -ne 0) {
    throw 'Docker Compose failed to build or start the local microservices.'
}

$identityPort = if ([string]::IsNullOrWhiteSpace($env:IDENTITY_SERVICE_PORT)) { '8081' } else { $env:IDENTITY_SERVICE_PORT }
$storesPort = if ([string]::IsNullOrWhiteSpace($env:STORE_SERVICE_PORT)) { '8082' } else { $env:STORE_SERVICE_PORT }
Write-Output "Identity and Tenants: http://127.0.0.1:$identityPort"
Write-Output "Stores and Configuration: http://127.0.0.1:$storesPort"
