$ErrorActionPreference = 'Stop'

$repoRoot = Split-Path -Parent $PSScriptRoot
$envFile = Join-Path $repoRoot '.env.local'
$composeFile = Join-Path $repoRoot 'compose.local.yml'
if (-not (Test-Path -LiteralPath $composeFile -PathType Leaf)) {
    $composeFile = Join-Path $repoRoot 'docker-compose.local.yml'
}
if (-not (Test-Path -LiteralPath $composeFile -PathType Leaf)) {
    throw 'Missing compose.local.yml (or legacy docker-compose.local.yml) in the repository root.'
}

if (-not (Test-Path -LiteralPath $envFile -PathType Leaf)) {
    throw 'Missing .env.local. Copy .env.local.example to .env.local and set local credentials.'
}

$values = @{}
foreach ($line in Get-Content -LiteralPath $envFile) {
    if ($line -match '^\s*([A-Za-z_][A-Za-z0-9_]*)\s*=(.*)$') {
        $value = $Matches[2].Trim()
        if ($value.Length -ge 2 -and $value.StartsWith('"') -and $value.EndsWith('"')) {
            $value = $value.Substring(1, $value.Length - 2)
        } elseif ($value.Length -ge 2 -and $value.StartsWith("'") -and $value.EndsWith("'")) {
            $value = $value.Substring(1, $value.Length - 2)
        }
        $values[$Matches[1]] = $value
    }
}

foreach ($name in @(
    'KEYCLOAK_ADMIN',
    'KEYCLOAK_ADMIN_PASSWORD',
    'IDENTITY_DB_USER',
    'IDENTITY_DB_PASSWORD',
    'STORE_DB_USER',
    'STORE_DB_PASSWORD',
    'CATALOG_DB_USER',
    'CATALOG_DB_PASSWORD',
    'INVENTORY_DB_USER',
    'INVENTORY_DB_PASSWORD',
    'WASTE_DB_USER',
    'WASTE_DB_PASSWORD',
    'STOREFRONT_DB_USER',
    'STOREFRONT_DB_PASSWORD',
    'ANALYTICS_DB_USER',
    'ANALYTICS_DB_PASSWORD',
    'ASSISTANT_MONGO_USER',
    'ASSISTANT_MONGO_PASSWORD',
    'ASSISTANT_RABBITMQ_USER',
    'ASSISTANT_RABBITMQ_PASSWORD',
    'GRAFANA_ADMIN_PASSWORD',
    'KEYCLOAK_ISSUER_URI'
)) {
    if ([string]::IsNullOrWhiteSpace($values[$name]) -or $values[$name] -eq 'CHANGE_ME') {
        throw "Set $name to a local value in .env.local."
    }
}

$issuer = [uri]$values['KEYCLOAK_ISSUER_URI']
if ($issuer.Scheme -ne 'http' -or $issuer.Port -ne 8080 -or
    $issuer.Host -notin @('127.0.0.1', 'localhost') -or
    $issuer.AbsolutePath.TrimEnd('/') -ne '/realms/vengaveci') {
    throw 'KEYCLOAK_ISSUER_URI must point to the local vengaveci realm on port 8080.'
}
$keycloakBaseUri = $issuer.GetLeftPart([System.UriPartial]::Authority)
$issuerUri = "$keycloakBaseUri/realms/vengaveci"

& docker compose -f $composeFile --env-file $envFile up -d
if ($LASTEXITCODE -ne 0) {
    throw 'docker compose failed to start the local dependencies.'
}

$discoveryUri = "$issuerUri/.well-known/openid-configuration"
$deadline = (Get-Date).AddMinutes(3)
$keycloakReady = $false

while ((Get-Date) -lt $deadline) {
    try {
        $null = Invoke-RestMethod -Uri $discoveryUri -Method Get -TimeoutSec 5
        $keycloakReady = $true
        break
    } catch {
        Start-Sleep -Seconds 5
    }
}

if (-not $keycloakReady) {
    throw 'Keycloak did not publish the vengaveci OpenID configuration within three minutes.'
}

$adminTokenUri = "$keycloakBaseUri/realms/master/protocol/openid-connect/token"
$adminToken = $null
$adminDeadline = (Get-Date).AddSeconds(60)
while ((Get-Date) -lt $adminDeadline) {
    try {
        $adminToken = Invoke-RestMethod -Uri $adminTokenUri -Method Post -ContentType 'application/x-www-form-urlencoded' -Body @{
            client_id = 'admin-cli'
            grant_type = 'password'
            username = $values['KEYCLOAK_ADMIN']
            password = $values['KEYCLOAK_ADMIN_PASSWORD']
        }
        break
    } catch {
        Start-Sleep -Seconds 2
    }
}
if ($null -eq $adminToken) {
    throw 'Keycloak became reachable but admin authentication did not succeed within one minute. Check the KEYCLOAK_ADMIN values in .env.local and recreate the Keycloak container if those values changed after its first startup.'
}
$headers = @{ Authorization = "Bearer $($adminToken.access_token)" }
$clientUri = "$keycloakBaseUri/admin/realms/vengaveci/clients?clientId=web"
$clients = Invoke-RestMethod -Uri $clientUri -Headers $headers -Method Get
$webClient = $clients | Where-Object { $_.clientId -eq 'web' } | Select-Object -First 1

if ($null -eq $webClient) {
    throw 'The web client was not found in the imported local realm.'
}

$localRedirect = 'http://localhost:5173/*'
$localOrigin = 'http://localhost:5173'
$clientRepresentation = @{}
if ($webClient -is [System.Collections.IDictionary]) {
    foreach ($key in $webClient.Keys) {
        $clientRepresentation[$key] = $webClient[$key]
    }
} else {
    foreach ($property in $webClient.PSObject.Properties) {
        if ($property.MemberType -in @('NoteProperty', 'Property')) {
            $clientRepresentation[$property.Name] = $property.Value
        }
    }
}
if (-not $clientRepresentation.ContainsKey('redirectUris')) {
    $clientRepresentation['redirectUris'] = @()
}
if (-not $clientRepresentation.ContainsKey('webOrigins')) {
    $clientRepresentation['webOrigins'] = @()
}
$redirectUris = @($clientRepresentation['redirectUris'])
$webOrigins = @($clientRepresentation['webOrigins'])
if ($redirectUris -notcontains $localRedirect) {
    $clientRepresentation['redirectUris'] = $redirectUris + $localRedirect
}
if ($webOrigins -notcontains $localOrigin) {
    $clientRepresentation['webOrigins'] = $webOrigins + $localOrigin
}

$clientBody = $clientRepresentation | ConvertTo-Json -Depth 50
$updateUri = "$keycloakBaseUri/admin/realms/vengaveci/clients/$($clientRepresentation['id'])"
$null = Invoke-RestMethod -Uri $updateUri -Headers $headers -Method Put -ContentType 'application/json' -Body $clientBody

& (Join-Path $PSScriptRoot 'local-enable-self-registration.ps1')

Write-Output 'Local dependencies are ready.'
Write-Output 'Keycloak:       http://127.0.0.1:8080'
Write-Output 'identity-tenant: http://127.0.0.1:8081'
Write-Output 'store-config:    http://127.0.0.1:8082'
Write-Output 'visual-catalog:  http://127.0.0.1:8083'
Write-Output 'inventory-kardex: http://127.0.0.1:8084'
Write-Output 'pos-sales:       http://127.0.0.1:8085'
Write-Output 'expenses-waste:  http://127.0.0.1:8086'
Write-Output 'promotion-rules: http://127.0.0.1:8087'
Write-Output 'storefront-orders: http://127.0.0.1:8088'
Write-Output 'analytics-audit: http://127.0.0.1:8089'
Write-Output 'ai-assistant: http://127.0.0.1:8090'
