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
    throw 'Missing .env.local. Run scripts/local-up.ps1 first and configure local credentials.'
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

foreach ($name in @('KEYCLOAK_ADMIN', 'KEYCLOAK_ADMIN_PASSWORD', 'KEYCLOAK_ISSUER_URI', 'IDENTITY_DB_USER', 'IDENTITY_DB_PASSWORD', 'CATALOG_DB_USER', 'CATALOG_DB_PASSWORD', 'INVENTORY_DB_USER', 'INVENTORY_DB_PASSWORD', 'WASTE_DB_USER', 'WASTE_DB_PASSWORD', 'STOREFRONT_DB_USER', 'STOREFRONT_DB_PASSWORD', 'ANALYTICS_DB_USER', 'ANALYTICS_DB_PASSWORD', 'ASSISTANT_MONGO_USER', 'ASSISTANT_MONGO_PASSWORD', 'ASSISTANT_RABBITMQ_USER', 'ASSISTANT_RABBITMQ_PASSWORD', 'GRAFANA_ADMIN_PASSWORD')) {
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
$realmBaseUri = "$keycloakBaseUri/realms/vengaveci"
$deadline = (Get-Date).AddMinutes(3)
$realmReady = $false
while ((Get-Date) -lt $deadline) {
    try {
        $null = Invoke-RestMethod -Uri "$realmBaseUri/.well-known/openid-configuration" -Method Get -TimeoutSec 5
        $realmReady = $true
        break
    } catch {
        Start-Sleep -Seconds 3
    }
}
if (-not $realmReady) {
    throw 'Keycloak did not publish the vengaveci realm. Run scripts/local-up.ps1 and inspect the Keycloak container logs.'
}

# Bootstrap the local service account with only the user-management capabilities this adapter uses.
$adminToken = $null
$adminDeadline = (Get-Date).AddSeconds(60)
while ((Get-Date) -lt $adminDeadline) {
    try {
        $adminToken = Invoke-RestMethod -Uri "$keycloakBaseUri/realms/master/protocol/openid-connect/token" `
            -Method Post -ContentType 'application/x-www-form-urlencoded' -Body @{
                client_id = 'admin-cli'
                grant_type = 'password'
                username = $values['KEYCLOAK_ADMIN']
                password = $values['KEYCLOAK_ADMIN_PASSWORD']
            } -TimeoutSec 5
        break
    } catch {
        Start-Sleep -Seconds 2
    }
}
if ($null -eq $adminToken) {
    throw 'Keycloak is up, but local admin authentication failed. Check KEYCLOAK_ADMIN credentials in .env.local.'
}

$headers = @{ Authorization = "Bearer $($adminToken.access_token)" }
$identityClient = Invoke-RestMethod -Uri "$keycloakBaseUri/admin/realms/vengaveci/clients?clientId=identity-tenant" -Headers $headers
$identityClient = @($identityClient) | Where-Object { $_.clientId -eq 'identity-tenant' } | Select-Object -First 1
if ($null -eq $identityClient) {
    throw 'The identity-tenant confidential client was not found in the imported realm.'
}

$serviceAccount = Invoke-RestMethod -Uri "$keycloakBaseUri/admin/realms/vengaveci/clients/$($identityClient.id)/service-account-user" -Headers $headers
$realmManagement = Invoke-RestMethod -Uri "$keycloakBaseUri/admin/realms/vengaveci/clients?clientId=realm-management" -Headers $headers
$realmManagement = @($realmManagement) | Where-Object { $_.clientId -eq 'realm-management' } | Select-Object -First 1
if ($null -eq $realmManagement) {
    throw 'Keycloak realm-management client was not found; cannot provision the identity service account.'
}

$assignedRoles = Invoke-RestMethod -Uri "$keycloakBaseUri/admin/realms/vengaveci/users/$($serviceAccount.id)/role-mappings/clients/$($realmManagement.id)" -Headers $headers
$assignedRoleNames = @($assignedRoles | ForEach-Object { $_.name })
$requiredRoleNames = @('manage-users', 'query-users', 'view-realm')
$rolesToAdd = @()
foreach ($roleName in $requiredRoleNames) {
    if ($assignedRoleNames -notcontains $roleName) {
        $role = Invoke-RestMethod -Uri "$keycloakBaseUri/admin/realms/vengaveci/clients/$($realmManagement.id)/roles/$roleName" -Headers $headers
        $rolesToAdd += $role
    }
}
if ($rolesToAdd.Count -gt 0) {
    $roleBody = ConvertTo-Json -InputObject @($rolesToAdd) -Depth 10
    $null = Invoke-RestMethod -Uri "$keycloakBaseUri/admin/realms/vengaveci/users/$($serviceAccount.id)/role-mappings/clients/$($realmManagement.id)" `
        -Headers $headers -Method Post -ContentType 'application/json' -Body $roleBody
}

$clientSecret = Invoke-RestMethod -Uri "$keycloakBaseUri/admin/realms/vengaveci/clients/$($identityClient.id)/client-secret" -Headers $headers
if ([string]::IsNullOrWhiteSpace($clientSecret.value)) {
    throw 'Keycloak did not return a client secret for identity-tenant.'
}

# Compose prefers process environment values over --env-file values. Keep the generated secret out of .env.local.
$previousSecret = [Environment]::GetEnvironmentVariable('IDENTITY_CLIENT_SECRET', 'Process')
try {
    $env:IDENTITY_CLIENT_SECRET = $clientSecret.value
    & docker compose -f $composeFile --env-file $envFile --profile microservices up -d --build identity-tenant store-config visual-catalog inventory-kardex pos-sales expenses-waste promotion-rules storefront-orders analytics-audit ai-assistant
    if ($LASTEXITCODE -ne 0) {
        throw 'Docker Compose failed to build or start the local microservices.'
    }
} finally {
    if ($null -eq $previousSecret) {
        Remove-Item Env:IDENTITY_CLIENT_SECRET -ErrorAction SilentlyContinue
    } else {
        $env:IDENTITY_CLIENT_SECRET = $previousSecret
    }
}

$identityPort = if ([string]::IsNullOrWhiteSpace($values['IDENTITY_SERVICE_PORT'])) { '8081' } else { $values['IDENTITY_SERVICE_PORT'] }
$storesPort = if ([string]::IsNullOrWhiteSpace($values['STORE_SERVICE_PORT'])) { '8082' } else { $values['STORE_SERVICE_PORT'] }
$catalogPort = if ([string]::IsNullOrWhiteSpace($values['CATALOG_SERVICE_PORT'])) { '8083' } else { $values['CATALOG_SERVICE_PORT'] }
$inventoryPort = if ([string]::IsNullOrWhiteSpace($values['INVENTORY_SERVICE_PORT'])) { '8084' } else { $values['INVENTORY_SERVICE_PORT'] }
$salesPort = if ([string]::IsNullOrWhiteSpace($values['SALES_SERVICE_PORT'])) { '8085' } else { $values['SALES_SERVICE_PORT'] }
$wastePort = if ([string]::IsNullOrWhiteSpace($values['WASTE_SERVICE_PORT'])) { '8086' } else { $values['WASTE_SERVICE_PORT'] }
$promotionsPort = if ([string]::IsNullOrWhiteSpace($values['PROMOTIONS_SERVICE_PORT'])) { '8087' } else { $values['PROMOTIONS_SERVICE_PORT'] }
$storefrontPort = if ([string]::IsNullOrWhiteSpace($values['STOREFRONT_SERVICE_PORT'])) { '8088' } else { $values['STOREFRONT_SERVICE_PORT'] }
$analyticsPort = if ([string]::IsNullOrWhiteSpace($values['ANALYTICS_SERVICE_PORT'])) { '8089' } else { $values['ANALYTICS_SERVICE_PORT'] }
$assistantPort = if ([string]::IsNullOrWhiteSpace($values['ASSISTANT_SERVICE_PORT'])) { '8090' } else { $values['ASSISTANT_SERVICE_PORT'] }
foreach ($service in @(
    @{ Name = 'identity-tenant'; Port = $identityPort },
    @{ Name = 'store-config'; Port = $storesPort },
    @{ Name = 'visual-catalog'; Port = $catalogPort },
    @{ Name = 'inventory-kardex'; Port = $inventoryPort },
    @{ Name = 'pos-sales'; Port = $salesPort },
    @{ Name = 'expenses-waste'; Port = $wastePort },
    @{ Name = 'promotion-rules'; Port = $promotionsPort },
    @{ Name = 'storefront-orders'; Port = $storefrontPort },
    @{ Name = 'analytics-audit'; Port = $analyticsPort },
    @{ Name = 'ai-assistant'; Port = $assistantPort }
)) {
    $healthDeadline = (Get-Date).AddMinutes(2)
    $serviceReady = $false
    while ((Get-Date) -lt $healthDeadline) {
        try {
            $health = Invoke-RestMethod -Uri "http://127.0.0.1:$($service.Port)/actuator/health/readiness" -TimeoutSec 3
            if ($health.status -eq 'UP') {
                $serviceReady = $true
                break
            }
        } catch {
            Start-Sleep -Seconds 3
        }
    }
    if (-not $serviceReady) {
        & docker compose -f $composeFile --env-file $envFile --profile microservices logs --tail 80 $service.Name
        throw "$($service.Name) did not become ready. Review the service log above."
    }
    Write-Output "$($service.Name): http://127.0.0.1:$($service.Port) (ready)"
}
