$ErrorActionPreference = 'Stop'

$repoRoot = Split-Path -Parent $PSScriptRoot
$envFile = Join-Path $repoRoot '.env.local'
$realmFile = Join-Path $repoRoot 'infra/keycloak/realm-export.json'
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

$keycloakBaseUri = 'http://127.0.0.1:8080'
$adminToken = Invoke-RestMethod -Uri "$keycloakBaseUri/realms/master/protocol/openid-connect/token" `
    -Method Post -ContentType 'application/x-www-form-urlencoded' -Body @{
        client_id = 'admin-cli'
        grant_type = 'password'
        username = $values['KEYCLOAK_ADMIN']
        password = $values['KEYCLOAK_ADMIN_PASSWORD']
    }
$headers = @{ Authorization = "Bearer $($adminToken.access_token)" }
$realmUri = "$keycloakBaseUri/admin/realms/vengaveci"
$realmDefinition = Get-Content -LiteralPath $realmFile -Raw | ConvertFrom-Json

# Local-only signup stays as a CUSTOMER by default. Owner access still requires
# a tenant membership and tenant_id issued through the Identity service.
$null = Invoke-RestMethod -Uri $realmUri -Headers $headers -Method Put `
    -ContentType 'application/json' -Body '{"registrationAllowed":true,"verifyEmail":false}'

$realmRolesUri = "$realmUri/roles"
$roles = Invoke-RestMethod -Uri $realmRolesUri -Headers $headers -Method Get
foreach ($roleDefinition in @($realmDefinition.roles.realm | Where-Object name -eq 'CUSTOMER')) {
    if (-not ($roles | Where-Object name -eq $roleDefinition.name)) {
        $roleBody = $roleDefinition | ConvertTo-Json -Depth 20
        $null = Invoke-RestMethod -Uri $realmRolesUri -Headers $headers -Method Post `
            -ContentType 'application/json' -Body $roleBody
    }
}

$scopeUri = "$realmUri/client-scopes"
$clientScopes = Invoke-RestMethod -Uri $scopeUri -Headers $headers -Method Get
foreach ($scopeDefinition in @($realmDefinition.clientScopes | Where-Object name -in @('profile', 'email'))) {
    $scope = $clientScopes | Where-Object name -eq $scopeDefinition.name | Select-Object -First 1
    if (-not $scope) {
        $scopeBody = $scopeDefinition | ConvertTo-Json -Depth 30
        $null = Invoke-RestMethod -Uri $scopeUri -Headers $headers -Method Post `
            -ContentType 'application/json' -Body $scopeBody
        $clientScopes = Invoke-RestMethod -Uri $scopeUri -Headers $headers -Method Get
        $scope = $clientScopes | Where-Object name -eq $scopeDefinition.name | Select-Object -First 1
    }
    foreach ($clientId in @('web', 'android', 'desktop')) {
        $client = Invoke-RestMethod -Uri "$realmUri/clients?clientId=$clientId" -Headers $headers -Method Get |
            Select-Object -First 1
        $defaultsUri = "$realmUri/clients/$($client.id)/default-client-scopes"
        $defaults = Invoke-RestMethod -Uri $defaultsUri -Headers $headers -Method Get
        if (-not ($defaults | Where-Object id -eq $scope.id)) {
            $null = Invoke-RestMethod -Uri "$defaultsUri/$($scope.id)" -Headers $headers -Method Put
        }
    }
}

Write-Output 'Keycloak local self-registration enabled.'
Write-Output 'Self-registered accounts receive no privileged role; OWNER and CASHIER still require Identity-managed tenant membership.'
