param(
    [string]$PublicOrigin = 'http://127.0.0.1:8089',
    [string]$MySqlAdminUser = 'root'
)

$ErrorActionPreference = 'Stop'
$backend = (Resolve-Path -LiteralPath (Join-Path $PSScriptRoot '../..')).ProviderPath
$target = Join-Path $backend 'employment-server/target'
$jar = Join-Path $target 'employment-server-0.1.0-SNAPSHOT.jar'
if (!(Test-Path -LiteralPath $jar)) { throw 'Build the backend JAR first.' }

$origin = [uri]$PublicOrigin
if (!$origin.IsAbsoluteUri -or $origin.Scheme -notin 'http', 'https' -or
    $origin.UserInfo -or $origin.AbsolutePath -ne '/' -or $origin.Query -or $origin.Fragment) {
    throw 'PublicOrigin must be the HTTP or HTTPS origin of the demo site.'
}
$publicBase = $origin.GetLeftPart([UriPartial]::Authority)
$runtime = Join-Path (Split-Path $backend -Parent) '.campus-runtime/demo-runtime'
New-Item -ItemType Directory -Path $runtime -Force | Out-Null

$database = 'employment_sms_demo'
$dbUser = 'employment_sms_demo'
$statePath = Join-Path $runtime 'database.json'
$keyPath = Join-Path $runtime 'operator-key.txt'
$pidPath = Join-Path $runtime 'server.pid'

function New-RandomHex([int]$Size) {
    $random = [Security.Cryptography.RandomNumberGenerator]::Create()
    try {
        $bytes = New-Object byte[] $Size
        $random.GetBytes($bytes)
        return ($bytes | ForEach-Object { $_.ToString('x2') }) -join ''
    } finally {
        $random.Dispose()
    }
}

$listener = [Net.NetworkInformation.IPGlobalProperties]::GetIPGlobalProperties().GetActiveTcpListeners() |
    Where-Object Port -eq 18081
if ($listener) { throw "Port 18081 is in use. The current demo process is recorded in $pidPath." }

if (!(Test-Path -LiteralPath $statePath)) {
    $adminArgs = @('--host=127.0.0.1', "--user=$MySqlAdminUser", '--default-character-set=utf8mb4')
    $previousEncoding = $OutputEncoding
    $previousPassword = $env:MYSQL_PWD
    try {
        $OutputEncoding = [Text.UTF8Encoding]::new($false)
        if (!$env:MYSQL_PWD) {
            $adminPassword = Read-Host 'Local MySQL administrator password' -AsSecureString
            $env:MYSQL_PWD = [PSCredential]::new($MySqlAdminUser, $adminPassword).GetNetworkCredential().Password
        }
        $existing = & mysql @adminArgs -N -B --execute="SELECT SCHEMA_NAME FROM information_schema.SCHEMATA WHERE SCHEMA_NAME='$database'"
        if ($LASTEXITCODE -ne 0) { throw 'Could not verify the local MySQL schema.' }
        if ($existing) { throw "The database $database already exists without local demo credentials." }

        $credentials = @{ password = (New-RandomHex 24); jwtSecret = (New-RandomHex 40) }
        $bootstrap = @"
CREATE DATABASE $database CHARACTER SET utf8mb4;
CREATE USER '$dbUser'@'127.0.0.1' IDENTIFIED BY '$($credentials.password)';
GRANT SELECT, INSERT, UPDATE, DELETE ON $database.* TO '$dbUser'@'127.0.0.1';
"@
        $bootstrap | & mysql @adminArgs
        if ($LASTEXITCODE -ne 0) { throw 'Could not create the isolated demo database and account.' }

        $resources = Join-Path $backend 'employment-server/src/main/resources'
        $seed = (Get-Content -LiteralPath (Join-Path $resources 'schema.sql') -Raw -Encoding UTF8),
                (Get-Content -LiteralPath (Join-Path $resources 'data.sql') -Raw -Encoding UTF8),
                'UPDATE sys_user SET status = 0;' -join [Environment]::NewLine
        $seed | & mysql @adminArgs $database
        if ($LASTEXITCODE -ne 0) { throw 'Demo database initialization did not finish.' }

        $credentials | ConvertTo-Json -Compress | Set-Content -LiteralPath $statePath -Encoding UTF8
        New-RandomHex 24 | Set-Content -LiteralPath $keyPath -Encoding ASCII
    } finally {
        $OutputEncoding = $previousEncoding
        $env:MYSQL_PWD = $previousPassword
    }
}

$saved = Get-Content -LiteralPath $statePath -Raw | ConvertFrom-Json
$operatorKey = (Get-Content -LiteralPath $keyPath -Raw).Trim()
$envValues = @{
    DEMO_DB_URL = 'jdbc:mysql://127.0.0.1:3306/' + $database + '?serverTimezone=Asia/Shanghai&useSSL=false&allowPublicKeyRetrieval=true'
    DEMO_DB_USERNAME = $dbUser
    DEMO_DB_PASSWORD = $saved.password
    DEMO_JWT_SECRET = $saved.jwtSecret
    DEMO_SMS_OPERATOR_KEY = $operatorKey
    DEMO_PUBLIC_ORIGIN = $publicBase
    DEMO_CORS_ORIGINS = "$publicBase,http://127.0.0.1:8089,http://localhost:8089"
}
$previousEnv = @{}
try {
    foreach ($name in $envValues.Keys) {
        $previousEnv[$name] = [Environment]::GetEnvironmentVariable($name, 'Process')
        [Environment]::SetEnvironmentVariable($name, $envValues[$name], 'Process')
    }
    $stamp = Get-Date -Format 'yyyyMMdd-HHmmss'
    $runtimeJar = Join-Path $runtime "demo-$stamp.jar"
    Copy-Item -LiteralPath $jar -Destination $runtimeJar
    $outputLog = Join-Path $runtime "demo-$stamp.log"
    $launch = @{
        FilePath = (Get-Command java.exe).Source
        ArgumentList = @('-jar', ('"' + $runtimeJar + '"'), '--spring.profiles.active=demo',
            '--server.port=18081', '--springdoc.api-docs.enabled=false', '--knife4j.enable=false',
            '--ai.gateway.deepseek.api-key=', '--ai.gateway.mimo.api-key=', '--ai.gateway.glm.api-key=')
        WorkingDirectory = $runtime
        RedirectStandardOutput = $outputLog
        RedirectStandardError = Join-Path $runtime "demo-$stamp.err.log"
        WindowStyle = 'Hidden'
        PassThru = $true
    }
    $process = Start-Process @launch
    $process.Id | Set-Content -LiteralPath $pidPath -Encoding ASCII
} finally {
    foreach ($name in $previousEnv.Keys) {
        [Environment]::SetEnvironmentVariable($name, $previousEnv[$name], 'Process')
    }
}

$ready = $false
for ($attempt = 0; $attempt -lt 25; $attempt++) {
    if ($process.HasExited) { throw "Demo backend exited. See $outputLog." }
    try {
        $reply = Invoke-RestMethod 'http://127.0.0.1:18081/api/v1/jobs?pageSize=1' -TimeoutSec 2
        if ($reply.code -eq 200) { $ready = $true; break }
    } catch {
        Start-Sleep -Seconds 1
    }
}
if (!$ready) { throw "Demo backend did not become ready. See $outputLog." }

Write-Output "Demo backend PID: $($process.Id)"
Write-Output "Pairing operator key file: $keyPath"
Write-Output "Demo backend log: $outputLog"
