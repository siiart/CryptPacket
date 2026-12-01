param([int]$ProxyPort = 25565)

$ErrorActionPreference = "Stop"
$root = Split-Path $PSScriptRoot -Parent
$compose = Join-Path $PSScriptRoot "docker\compose.yml"
$client = Join-Path $PSScriptRoot "client\build\install\client\bin\client.bat"
# PROXY_DIR selects another proxy directory (e.g. proxy-v3 with VELOCITY_VERSION=3.4.0-SNAPSHOT for Velocity 3.x).
$proxyDir = if ($env:PROXY_DIR) { $env:PROXY_DIR } else { "proxy" }
$configFile = Join-Path $PSScriptRoot "docker\$proxyDir\plugins\cryptpacket\config.toml"
$failed = 0

function Write-Config([bool]$require) {
    $value = if ($require) { "true" } else { "false" }
    $dir = Split-Path $configFile -Parent
    New-Item -ItemType Directory -Force $dir | Out-Null
    [IO.File]::WriteAllText($configFile, "require-encryption = $value`n", (New-Object Text.UTF8Encoding($false)))
}

# Native stderr captured with 2>&1 must not become a terminating error (Windows PowerShell 5.1).
function Start-Proxy {
    $ErrorActionPreference = "Continue"
    docker compose -f $compose up -d --force-recreate velocity | Out-Null
    for ($i = 0; $i -lt 40; $i++) {
        if ((docker compose -f $compose logs velocity 2>&1 | Out-String) -match "Done \(") { return }
        Start-Sleep -Seconds 3
    }
    throw "proxy did not start"
}

function Invoke-Client([string]$mode) {
    $ErrorActionPreference = "Continue"
    Start-Sleep -Seconds 5
    $output = & $client localhost $ProxyPort Tester $mode 2>&1 | Out-String
    [pscustomobject]@{ Code = $LASTEXITCODE; Output = $output }
}

function Assert-That([string]$name, [bool]$condition) {
    if ($condition) { Write-Host "PASS $name" } else { Write-Host "FAIL $name"; $script:failed++ }
}

Push-Location $root
try {
    gradle :velocity:jar :integration:client:installDist --console=plain -q
    if ($LASTEXITCODE -ne 0) { throw "build failed" }
    docker compose -f $compose up -d session | Out-Null

    Write-Config $false
    Start-Proxy
    $r = Invoke-Client "cryptpacket"
    Assert-That "optional: cryptpacket client upgrades" ($r.Code -eq 0 -and $r.Output -match "record_layer=true")
    $r = Invoke-Client "vanilla"
    Assert-That "optional: vanilla client continues" ($r.Code -eq 0 -and $r.Output -match "record_layer=false")
    $r = Invoke-Client "inject"
    Assert-That "optional: injected plaintext is refused" ($r.Code -ne 0 -and $r.Output -notmatch "LOGIN_SUCCESS")

    Write-Config $true
    Start-Proxy
    $r = Invoke-Client "cryptpacket"
    Assert-That "required: cryptpacket client upgrades" ($r.Code -eq 0 -and $r.Output -match "record_layer=true")
    $r = Invoke-Client "vanilla"
    Assert-That "required: vanilla client is disconnected with the reason" `
        ($r.Code -ne 0 -and $r.Output -notmatch "LOGIN_SUCCESS" -and $r.Output -match "DISCONNECT .*requires CryptPacket encryption")

    $ErrorActionPreference = "Continue"
    $info = docker compose -f $compose logs velocity 2>&1 | Out-String
    Assert-That "startup logs the key fingerprint" ($info -match "key fingerprint SHA256:")
}
finally {
    docker compose -f $compose down | Out-Null
    Pop-Location
}

if ($failed -gt 0) { Write-Host "$failed check(s) failed"; exit 1 }
Write-Host "all checks passed"
