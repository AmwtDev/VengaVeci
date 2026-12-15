$ErrorActionPreference = 'Stop'

$repoRoot = Split-Path -Parent $PSScriptRoot
$envFile = Join-Path $repoRoot '.env.local'
$tenantId = '5a3df90e-cc18-4ca8-9abd-f09b24b5fc9d'
$username = 'am32-test-user'
$issuerUri = $null
$adminBaseUri = $null
$failures = 0

function Write-Check {
    param(
        [Parameter(Mandatory = $true)][string]$Name,
        [Parameter(Mandatory = $true)][bool]$Passed
    )

    if ($Passed) {
        Write-Output "PASS $Name"
    } else {
        Write-Output "FAIL $Name"
        $script:failures++
    }
}

function Get-HttpStatus {
    param(
        [Parameter(Mandatory = $true)][string]$Uri,
        [string]$AccessToken
    )

    $headers = @{}
    if (-not [string]::IsNullOrWhiteSpace($AccessToken)) {
        $headers.Authorization = "Bearer $AccessToken"
    }

    try {
        $response = Invoke-WebRequest -Uri $Uri -Method Get -Headers $headers -TimeoutSec 10
        return [int]$response.StatusCode
    } catch {
        $response = $_.Exception.Response
        if ($null -ne $response -and $null -ne $response.StatusCode) {
            return [int]$response.StatusCode
        }
        throw "Request to $Uri failed with $($_.Exception.GetType().Name)."
    }
}

function Wait-ServiceHealth {
    param(
        [Parameter(Mandatory = $true)][string]$Name,
        [Parameter(Mandatory = $true)][string]$Uri
    )

    $deadline = (Get-Date).AddMinutes(2)
    while ((Get-Date) -lt $deadline) {
        try {
            $health = Invoke-RestMethod -Uri $Uri -Method Get -TimeoutSec 5
            if ($health.status -eq 'UP') {
                return $health
            }
        } catch {
            Start-Sleep -Seconds 2
        }
    }

    throw "$Name did not become healthy within two minutes. Check its Docker Compose logs."
}

function New-PkceValue {
    $bytes = New-Object byte[] 32
    $generator = [System.Security.Cryptography.RandomNumberGenerator]::Create()
    try {
        $generator.GetBytes($bytes)
    } finally {
        $generator.Dispose()
    }

    return [Convert]::ToBase64String($bytes).TrimEnd('=').Replace('+', '-').Replace('/', '_')
}

function Get-JwtClaims {
    param([Parameter(Mandatory = $true)][string]$Token)

    $segments = $Token.Split('.')
    if ($segments.Length -ne 3) {
        throw 'Keycloak returned a token with an invalid format.'
    }

    $payload = $segments[1].Replace('-', '+').Replace('_', '/')
    switch ($payload.Length % 4) {
        2 { $payload += '==' }
        3 { $payload += '=' }
    }

    $json = [System.Text.Encoding]::UTF8.GetString([Convert]::FromBase64String($payload))
    return $json | ConvertFrom-Json
}

if (-not (Test-Path -LiteralPath $envFile -PathType Leaf)) {
    Write-Output 'FAIL .env.local exists'
    exit 1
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

foreach ($name in @('KEYCLOAK_ADMIN', 'KEYCLOAK_ADMIN_PASSWORD', 'KEYCLOAK_ISSUER_URI', 'TEST_USER_PASSWORD')) {
    if ([string]::IsNullOrWhiteSpace($values[$name]) -or $values[$name] -eq 'CHANGE_ME') {
        Write-Output "FAIL .env.local contains $name"
        exit 1
    }
}

$issuer = [uri]$values['KEYCLOAK_ISSUER_URI']
if ($issuer.Scheme -ne 'http' -or $issuer.Port -ne 8080 -or
    $issuer.Host -notin @('127.0.0.1', 'localhost') -or
    $issuer.AbsolutePath.TrimEnd('/') -ne '/realms/vengaveci') {
    Write-Output 'FAIL KEYCLOAK_ISSUER_URI must target the local vengaveci realm.'
    exit 1
}
$keycloakBaseUri = $issuer.GetLeftPart([System.UriPartial]::Authority)
$issuerUri = "$keycloakBaseUri/realms/vengaveci"
$adminBaseUri = "$keycloakBaseUri/admin/realms/vengaveci"

try {
    $adminToken = Invoke-RestMethod -Uri "$keycloakBaseUri/realms/master/protocol/openid-connect/token" -Method Post -ContentType 'application/x-www-form-urlencoded' -Body @{
        client_id = 'admin-cli'
        grant_type = 'password'
        username = $values['KEYCLOAK_ADMIN']
        password = $values['KEYCLOAK_ADMIN_PASSWORD']
    }
    $adminHeaders = @{ Authorization = "Bearer $($adminToken.access_token)" }

    $userQuery = [uri]::EscapeDataString($username)
    $users = @(Invoke-RestMethod -Uri "$adminBaseUri/users?username=$userQuery&exact=true" -Headers $adminHeaders -Method Get)
    $user = $users | Where-Object { $_.username -eq $username } | Select-Object -First 1
    if ($null -eq $user) {
        $newUser = @{
            username = $username
            enabled = $true
            attributes = @{ tenant_id = @($tenantId) }
        } | ConvertTo-Json -Depth 10
        $null = Invoke-RestMethod -Uri "$adminBaseUri/users" -Headers $adminHeaders -Method Post -ContentType 'application/json' -Body $newUser
        $users = @(Invoke-RestMethod -Uri "$adminBaseUri/users?username=$userQuery&exact=true" -Headers $adminHeaders -Method Get)
        $user = $users | Where-Object { $_.username -eq $username } | Select-Object -First 1
    } elseif ($null -eq $user.attributes -or @($user.attributes.tenant_id) -notcontains $tenantId) {
        if ($null -eq $user.attributes) {
            $user | Add-Member -MemberType NoteProperty -Name attributes -Value ([pscustomobject]@{}) -Force
        }
        $user.attributes | Add-Member -MemberType NoteProperty -Name tenant_id -Value @($tenantId) -Force
        $userBody = $user | ConvertTo-Json -Depth 20
        $null = Invoke-RestMethod -Uri "$adminBaseUri/users/$($user.id)" -Headers $adminHeaders -Method Put -ContentType 'application/json' -Body $userBody
    }

    if ($null -eq $user) {
        throw 'The local test user could not be created or found.'
    }

    Write-Check -Name 'test user exists or was created' -Passed $true
    $null = Invoke-RestMethod -Uri "$adminBaseUri/users/$($user.id)/reset-password" -Headers $adminHeaders -Method Put -ContentType 'application/json' -Body (@{
        type = 'password'
        value = $values['TEST_USER_PASSWORD']
        temporary = $false
    } | ConvertTo-Json -Depth 5)
    Write-Check -Name 'test user password configured' -Passed $true

    $role = Invoke-RestMethod -Uri "$adminBaseUri/roles/OWNER" -Headers $adminHeaders -Method Get
    $roleMappings = @(Invoke-RestMethod -Uri "$adminBaseUri/users/$($user.id)/role-mappings/realm" -Headers $adminHeaders -Method Get)
    if ($roleMappings.name -notcontains 'OWNER') {
        $roleBody = ConvertTo-Json -InputObject @($role) -Depth 10
        $null = Invoke-RestMethod -Uri "$adminBaseUri/users/$($user.id)/role-mappings/realm" -Headers $adminHeaders -Method Post -ContentType 'application/json' -Body $roleBody
    }
    Write-Check -Name 'OWNER realm role assigned' -Passed $true

    $identityClient = @(Invoke-RestMethod -Uri "$adminBaseUri/clients?clientId=identity-tenant" -Headers $adminHeaders -Method Get) |
        Where-Object { $_.clientId -eq 'identity-tenant' } |
        Select-Object -First 1
    if ($null -eq $identityClient) {
        throw 'The identity-tenant client was not found in the local realm.'
    }
    $identitySecret = Invoke-RestMethod -Uri "$adminBaseUri/clients/$($identityClient.id)/client-secret" -Headers $adminHeaders -Method Get
    $wrongAudienceToken = Invoke-RestMethod -Uri "$issuerUri/protocol/openid-connect/token" -Method Post -ContentType 'application/x-www-form-urlencoded' -Body @{
        client_id = 'identity-tenant'
        client_secret = $identitySecret.value
        grant_type = 'client_credentials'
    }
    $wrongAudienceClaims = Get-JwtClaims -Token $wrongAudienceToken.access_token
    $wrongAudiences = @($wrongAudienceClaims.aud)
    $hasWrongAudience = $wrongAudiences -notcontains 'vengaveci-api'
    Write-Check -Name 'identity-tenant token lacks the API audience' -Passed $hasWrongAudience

    $verifier = New-PkceValue
    $hasher = [System.Security.Cryptography.SHA256]::Create()
    try {
        $challengeBytes = $hasher.ComputeHash([System.Text.Encoding]::ASCII.GetBytes($verifier))
    } finally {
        $hasher.Dispose()
    }
    $challenge = [Convert]::ToBase64String($challengeBytes).TrimEnd('=').Replace('+', '-').Replace('/', '_')
    $state = New-PkceValue
    $redirectUri = 'http://localhost:5173/callback'
    $authorizeUri = "$issuerUri/protocol/openid-connect/auth?client_id=web&redirect_uri=$([uri]::EscapeDataString($redirectUri))&response_type=code&scope=openid&code_challenge=$challenge&code_challenge_method=S256&state=$state&prompt=login&login_hint=$username"
    $listener = [System.Net.HttpListener]::new()
    $listener.Prefixes.Add('http://localhost:5173/')
    $listener.Start()

    try {
        Write-Output "Complete the Keycloak sign-in in the browser as $username."
        Start-Process -FilePath $authorizeUri
        $pendingRequest = $listener.BeginGetContext($null, $null)
        if (-not $pendingRequest.AsyncWaitHandle.WaitOne([TimeSpan]::FromMinutes(3))) {
            throw 'Timed out waiting for the local PKCE callback.'
        }

        $context = $listener.EndGetContext($pendingRequest)
        $authorizationCode = $context.Request.QueryString['code']
        $returnedState = $context.Request.QueryString['state']
        $authError = $context.Request.QueryString['error']

        $page = [System.Text.Encoding]::UTF8.GetBytes('<html><body>Authentication received. Return to PowerShell.</body></html>')
        $context.Response.ContentType = 'text/html; charset=utf-8'
        $context.Response.ContentLength64 = $page.Length
        $context.Response.OutputStream.Write($page, 0, $page.Length)
        $context.Response.Close()

        if (-not [string]::IsNullOrWhiteSpace($authError)) {
            throw 'Keycloak returned an authorization error.'
        }
        if ($returnedState -cne $state -or [string]::IsNullOrWhiteSpace($authorizationCode)) {
            throw 'The PKCE callback state was invalid or the authorization code was missing.'
        }
    } finally {
        $listener.Stop()
        $listener.Close()
    }

    $tokenResponse = Invoke-RestMethod -Uri "$issuerUri/protocol/openid-connect/token" -Method Post -ContentType 'application/x-www-form-urlencoded' -Body @{
        client_id = 'web'
        grant_type = 'authorization_code'
        code = $authorizationCode
        redirect_uri = $redirectUri
        code_verifier = $verifier
    }
    $webToken = $tokenResponse.access_token
    if ([string]::IsNullOrWhiteSpace($webToken)) {
        throw 'Keycloak did not return an access token.'
    }

    $claims = Get-JwtClaims -Token $webToken
    $roles = @()
    if ($null -ne $claims.roles) {
        $roles += @($claims.roles)
    }
    if ($null -ne $claims.realm_access -and $null -ne $claims.realm_access.roles) {
        $roles += @($claims.realm_access.roles)
    }
    $roles = @($roles | Select-Object -Unique)
    $audiences = @($claims.aud)
    Write-Output "sub: $($claims.sub)"
    Write-Output "tenant_id: $($claims.tenant_id)"
    Write-Output "roles: [$($roles -join ', ')]"
    Write-Output "iss: $($claims.iss)"
    Write-Output "aud: [$($audiences -join ', ')]"
    Write-Check -Name 'sub is present' -Passed (-not [string]::IsNullOrWhiteSpace($claims.sub))
    Write-Check -Name 'tenant_id is present and expected' -Passed ($claims.tenant_id -eq $tenantId)
    Write-Check -Name 'OWNER role is present' -Passed ($roles -contains 'OWNER')
    Write-Check -Name 'issuer matches the local realm' -Passed ($claims.iss -eq $issuerUri)
    Write-Check -Name 'audience contains vengaveci-api' -Passed ($audiences -contains 'vengaveci-api')

    $identityHealth = Wait-ServiceHealth -Name 'identity-tenant' -Uri 'http://127.0.0.1:8081/actuator/health'
    Write-Check -Name 'identity-tenant health is UP' -Passed ($identityHealth.status -eq 'UP')
    $storeHealth = Wait-ServiceHealth -Name 'store-config' -Uri 'http://127.0.0.1:8082/actuator/health'
    Write-Check -Name 'store-config health is UP' -Passed ($storeHealth.status -eq 'UP')

    $identityInfoUri = 'http://127.0.0.1:8081/actuator/info'
    $storeInfoUri = 'http://127.0.0.1:8082/actuator/info'
    Write-Check -Name 'identity-tenant rejects a request without a token' -Passed ((Get-HttpStatus -Uri $identityInfoUri) -eq 401)
    Write-Check -Name 'store-config rejects a request without a token' -Passed ((Get-HttpStatus -Uri $storeInfoUri) -eq 401)
    Write-Check -Name 'identity-tenant accepts the web token' -Passed ((Get-HttpStatus -Uri $identityInfoUri -AccessToken $webToken) -eq 200)
    Write-Check -Name 'store-config accepts the web token' -Passed ((Get-HttpStatus -Uri $storeInfoUri -AccessToken $webToken) -eq 200)
    Write-Check -Name 'identity-tenant rejects a token without the API audience' -Passed ((Get-HttpStatus -Uri $identityInfoUri -AccessToken $wrongAudienceToken.access_token) -eq 401)
    Write-Check -Name 'store-config rejects a token without the API audience' -Passed ((Get-HttpStatus -Uri $storeInfoUri -AccessToken $wrongAudienceToken.access_token) -eq 401)
} catch {
    Write-Output "FAIL local verification setup or request ($($_.Exception.GetType().Name)); sensitive token data was not displayed."
    exit 1
}

if ($failures -gt 0) {
    exit 1
}

Write-Output 'All local verification checks passed.'
