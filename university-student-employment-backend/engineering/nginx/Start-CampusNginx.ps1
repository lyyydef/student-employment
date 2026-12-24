param(
    [string]$LanAddress,
    [ValidateRange(16, 32)][int]$LanPrefixLength = 24
)

$ErrorActionPreference = 'Stop'
$backend = (Resolve-Path -LiteralPath (Join-Path $PSScriptRoot '../..')).ProviderPath
$workspace = Split-Path $backend -Parent
$dist = (Resolve-Path -LiteralPath (Join-Path $workspace 'employment-front/dist')).ProviderPath.Replace('\', '/')
$demoDistFolder = Join-Path $workspace 'employment-front/dist-demo'
if (!(Test-Path -LiteralPath "$dist/index.html") -or !(Test-Path -LiteralPath "$demoDistFolder/index.html")) {
    throw 'Run npm run build and npm run build:demo in employment-front before starting Nginx.'
}
$demoDist = (Resolve-Path -LiteralPath $demoDistFolder).ProviderPath.Replace('\', '/')

$version = '1.31.10'
$runtime = Join-Path $workspace '.campus-runtime'
$nginx = Join-Path $runtime "nginx-$version"
$exe = Join-Path $nginx 'nginx.exe'
if (!(Test-Path -LiteralPath $exe)) {
    New-Item -ItemType Directory -Force -Path $runtime | Out-Null
    $archive = Join-Path $runtime "nginx-$version.zip"
    Invoke-WebRequest -Uri "https://nginx.org/download/nginx-$version.zip" -OutFile $archive
    Expand-Archive -LiteralPath $archive -DestinationPath $runtime -Force
}

$listen = ''
$allow = ''
if ($LanAddress) {
    if ($LanAddress -notmatch '^(10\.|192\.168\.|172\.(1[6-9]|2[0-9]|3[01])\.)') {
        throw 'LanAddress must be a private IPv4 address assigned to this machine.'
    }
    $address = [System.Net.IPAddress]::Parse($LanAddress)
    if ($address.AddressFamily -ne [Net.Sockets.AddressFamily]::InterNetwork) {
        throw 'LanAddress must be IPv4.'
    }
    $interfaces = [Net.NetworkInformation.NetworkInterface]::GetAllNetworkInterfaces()
    $localAddresses = foreach ($interface in $interfaces) { $interface.GetIPProperties().UnicastAddresses }
    if (!($localAddresses | Where-Object { $_.Address.Equals($address) -and $_.PrefixLength -eq $LanPrefixLength })) {
        throw 'The LAN address and prefix must match a local network interface.'
    }

    $bytes = $address.GetAddressBytes()
    for ($i = 0; $i -lt $bytes.Length; $i++) {
        $bits = [Math]::Max(0, [Math]::Min(8, $LanPrefixLength - 8 * $i))
        $mask = 256 - [int][Math]::Pow(2, 8 - $bits)
        $bytes[$i] = $bytes[$i] -band $mask
    }
    $subnet = [Net.IPAddress]::new($bytes).ToString()
    $listen = "listen $($address):8089;"
    $allow = "allow $subnet/$LanPrefixLength;"
}

$conf = Join-Path $nginx 'conf'
Copy-Item -LiteralPath (Join-Path $PSScriptRoot 'campus-site.conf') -Destination $conf -Force
$keyPath = Join-Path $runtime 'main-runtime/.env.sms-preview'
$previewKey = ''
if (Test-Path -LiteralPath $keyPath) {
    $previewKey = (Get-Content -LiteralPath $keyPath -Raw).Trim()
    if ($previewKey -cnotmatch '^[a-f0-9]{64}$') { throw 'Invalid local SMS preview key format.' }
}
$previewMap = @'
map "$server_port:$request_method:$uri" $campus_sms_preview_key {
    default "";
    "8088:POST:/api/v1/auth/login/sms/code" "@PREVIEW_KEY@";
    "8088:POST:/api/v1/auth/phone/code" "@PREVIEW_KEY@";
}
'@
[IO.File]::WriteAllText((Join-Path $conf '.env.sms-preview.conf'), $previewMap.Replace('@PREVIEW_KEY@', $previewKey), [Text.UTF8Encoding]::new($false))
$template = Get-Content -LiteralPath (Join-Path $PSScriptRoot 'windows.conf.template') -Raw
$generated = $template.Replace('@FRONTEND_DIST@', $dist).Replace('@FRONTEND_DEMO_DIST@', $demoDist).
    Replace('@LAN_LISTEN@', $listen).Replace('@LAN_ALLOW@', $allow)
[IO.File]::WriteAllText((Join-Path $conf 'campus.conf'), $generated, [Text.UTF8Encoding]::new($false))

$prefix = $nginx.Replace('\', '/') + '/'
& $exe -p $prefix -c conf/campus.conf -t
if ($LASTEXITCODE -ne 0) { throw 'Nginx configuration validation failed.' }

$pidFile = Join-Path $nginx 'logs/campus.pid'
$nginxProcess = $null
if (Test-Path -LiteralPath $pidFile) {
    $masterId = 0
    if ([int]::TryParse([string](Get-Content -LiteralPath $pidFile -Raw), [ref]$masterId) -and $masterId -gt 0) {
        $nginxProcess = Get-Process -Id $masterId -ErrorAction SilentlyContinue
    }
}
if ($nginxProcess) {
    if ($nginxProcess.Path -ne $exe) { throw 'The Nginx PID file points to a different executable.' }
    & $exe -p $prefix -c conf/campus.conf -s reload
    if ($LASTEXITCODE -ne 0) { throw 'Nginx reload failed.' }
} else {
    Start-Process -FilePath $exe -WorkingDirectory $nginx -ArgumentList @('-c', 'conf/campus.conf') -WindowStyle Hidden
}

Write-Output 'Main preview: http://127.0.0.1:8088/'
Write-Output 'Demo console: http://127.0.0.1:8089/demo-sms'
if ($LanAddress) { Write-Output "LAN demo: http://$($LanAddress):8089/demo-sms" }
