# A real Minecraft client (Fabric, 1.21.x) joins a Bukkit-family server that runs the CryptPacket Bukkit plugin,
# directly or through the Velocity plugin. Requires Docker Desktop. Offline mode backend.
#   -Mode mod      the CryptPacket client encrypts and joins the world (production-like runtime, harness build)
#   -Mode vanilla  a client without any mod joins (the vanilla fallback)
# The server log is checked for errors after the clients, a /cryptpacket info command and a graceful stop.
#
#   -Proxy velocity   the clients connect to Velocity (port 25565), which forwards to the server
#   -ProxyRequires    "require-encryption = true" on the proxy
#   -BackendRequires  "require-encryption: true" on the server. Behind a proxy this refuses the proxy itself
#                     (see README); combine with -ExpectRefused, which checks that nobody gets in.
param(
    [string]$ServerType = "PAPER",
    [string]$McVersion = "1.21.8",
    [ValidateSet("mod", "vanilla", "both")][string]$Mode = "both",
    [ValidateSet("none", "velocity")][string]$Proxy = "none",
    [switch]$ProxyRequires,
    [switch]$BackendRequires,
    [switch]$ExpectRefused,
    [int]$TimeoutSeconds = 360
)

$ErrorActionPreference = "Stop"
$root = Split-Path $PSScriptRoot -Parent
$compose = Join-Path $PSScriptRoot "docker\compose.yml"
$work = Join-Path $root ".tmp\smoke-server-$ServerType-$Proxy"
$port = if ($Proxy -eq "velocity") { 25565 } else { 25568 }
$proxyConfig = Join-Path $PSScriptRoot "docker\proxy\plugins\cryptpacket\config.toml"
$failed = 0

function Write-Utf8([string]$path, [string]$text) {
    New-Item -ItemType Directory -Force (Split-Path $path -Parent) | Out-Null
    [IO.File]::WriteAllText($path, $text, (New-Object Text.UTF8Encoding($false)))
}

function Get-Logs([string]$service = "paper") {
    $ErrorActionPreference = "Continue"
    docker compose -f $compose --profile paper logs $service 2>&1 | Out-String
}

function Get-JoinCount { ([regex]::Matches((Get-Logs), "joined the game")).Count }

function Stop-Client {
    Get-CimInstance Win32_Process -Filter "Name = 'java.exe' OR Name = 'javaw.exe'" |
        Where-Object { $_.CommandLine -match "net\.fabricmc\.devlaunchinjector|KnotClient" } |
        ForEach-Object { Stop-Process -Id $_.ProcessId -Force -ErrorAction SilentlyContinue }
}

function Assert-That([string]$name, [bool]$condition) {
    if ($condition) { Write-Host "PASS $name" } else { Write-Host "FAIL $name"; $script:failed++ }
}

# Runs one client launch; stops it as soon as the server reports one more player than $baseline (when given).
function Invoke-Client([string[]]$gradleArgs, [int]$baseline = -1) {
    $ErrorActionPreference = "Continue"
    Stop-Client
    $log = Join-Path $work ("client-" + [guid]::NewGuid().ToString("N") + ".log")
    $command = "gradle " + ($gradleArgs -join " ") + " > `"$log`" 2>&1"
    $process = Start-Process -FilePath "cmd.exe" -ArgumentList "/c", $command -WindowStyle Hidden -PassThru
    $deadline = (Get-Date).AddSeconds($TimeoutSeconds)
    while (-not $process.HasExited -and (Get-Date) -lt $deadline) {
        if ($baseline -ge 0 -and (Get-JoinCount) -gt $baseline) { break }
        Start-Sleep -Seconds 3
    }
    Stop-Client
    & taskkill /T /F /PID $process.Id 2>&1 | Out-Null
    Get-Content $log -Raw -ErrorAction SilentlyContinue
}

function Get-Flag([bool]$value) { $value.ToString().ToLower() }

Push-Location $root
try {
    Remove-Item $work -Recurse -Force -ErrorAction SilentlyContinue
    New-Item -ItemType Directory -Force (Join-Path $work "plugins") | Out-Null
    gradle :bukkit:jar :velocity:jar :fabric:mc-1.21:remapJar "-PwithHarness=true" --console=plain -q
    if ($LASTEXITCODE -ne 0) { throw "build failed" }
    $harness = Join-Path $work "harness.jar"
    Copy-Item (Get-ChildItem (Join-Path $root "fabric\mc-1.21\build\libs") -Filter "cryptpacket-fabric-*.jar" |
        Where-Object { $_.Name -notmatch "sources|dev" } | Sort-Object LastWriteTime -Descending |
        Select-Object -First 1).FullName $harness
    Copy-Item (Join-Path $root "bukkit\build\libs\cryptpacket-bukkit-0.1.0.jar") (Join-Path $work "plugins")
    Write-Utf8 (Join-Path $work "plugins\CryptPacket\config.yml") (
        "suites:`n  - noise-nxhfs-25519+mlkem768-chachapoly-sha256`n  - noise-nx-25519-chachapoly-sha256`n  - noise-nx-25519-aesgcm-sha256`nrequire-encryption: " +
        (Get-Flag $BackendRequires) + "`n")

    $ErrorActionPreference = "Continue"
    docker compose -f $compose --profile paper --profile bungee --profile backend down -v 2>&1 | Out-Null
    $env:PAPER_PLUGINS_DIR = Join-Path $work "plugins"
    $env:PAPER_TYPE = $ServerType
    $env:PAPER_VERSION = $McVersion
    if ($Proxy -eq "velocity") {
        # Velocity's configuration expects its backend under the name "minecraft".
        $env:PAPER_ALIAS = "minecraft"
        Write-Utf8 $proxyConfig ("require-encryption = " + (Get-Flag $ProxyRequires) + "`n")
    }
    docker compose -f $compose --profile paper up -d paper 2>&1 | Out-Null
    for ($i = 0; $i -lt 120 -and (Get-Logs) -notmatch "Done \("; $i++) { Start-Sleep -Seconds 3 }
    if ($Proxy -eq "velocity") {
        docker compose -f $compose --profile paper up -d velocity 2>&1 | Out-Null
        for ($i = 0; $i -lt 120 -and (Get-Logs "velocity") -notmatch "Done \("; $i++) { Start-Sleep -Seconds 3 }
    }
    $ErrorActionPreference = "Stop"

    $label = "${ServerType} ${McVersion}" + $(if ($Proxy -ne "none") { " via $Proxy" } else { "" })
    $base = @(":fabric:mc-1.21:runProductionClient", "--console=plain", "`"-Dcryptpacket.autoconnect=localhost:$port`"",
        "`"-Pmc=$McVersion`"")
    if ($Mode -in @("mod", "both")) {
        $before = Get-JoinCount
        $out = Invoke-Client ($base + @("`"-Dcryptpacket.configDir=$(Join-Path $work 'cfg')`"", "`"-PprodJar=$harness`""))
        if ($ExpectRefused) {
            Assert-That "${label}: the CryptPacket client does not get in" ((Get-JoinCount) -eq $before)
        }
        else {
            Assert-That "${label}: the CryptPacket client encrypts and joins" `
                ($out -match "record_layer=true" -and $out -match "play_joined")
            Assert-That "${label}: the server reports the player" ((Get-JoinCount) -gt $before)
        }
    }
    if ($Mode -in @("vanilla", "both")) {
        $options = Join-Path $root "fabric\mc-1.21\run-prod-$McVersion\options.txt"
        New-Item -ItemType Directory -Force (Split-Path $options -Parent) | Out-Null
        $lines = @(if (Test-Path $options) { Get-Content $options | Where-Object { $_ -notmatch "^onboardAccessibility:" } })
        [IO.File]::WriteAllLines($options, ($lines + "onboardAccessibility:false"), (New-Object Text.UTF8Encoding($false)))
        $before = Get-JoinCount
        $null = Invoke-Client ($base + @("-PnoMods=true", "`"-PquickPlay=localhost:$port`"")) $before
        if ($ExpectRefused) {
            Assert-That "${label}: a client without any mod does not get in" ((Get-JoinCount) -eq $before)
        }
        else {
            Assert-That "${label}: a client without any mod joins" ((Get-JoinCount) -gt $before)
        }
    }

    $ErrorActionPreference = "Continue"
    $info = docker compose -f $compose --profile paper exec -T paper rcon-cli "cryptpacket info" 2>&1 | Out-String
    Assert-That "/cryptpacket info answers" ($info -match "SHA256:")
    docker compose -f $compose --profile paper stop paper 2>&1 | Out-Null
    $logs = Get-Logs
    Assert-That "the plugin is disabled cleanly at shutdown" ($logs -match "Disabling CryptPacket")
    if ($ExpectRefused) {
        Write-Host "  backend log:"
        $logs -split "`n" | Where-Object { $_ -match "\[CryptPacket\]" } | Select-Object -Last 4 | ForEach-Object { Write-Host "    $_" }
    }
    else {
        # Anything that names the plugin, plus any stack trace, counts as a plugin error.
        $bad = $logs -split "`n" | Where-Object { $_ -match "\[CryptPacket\].*(WARN|SEVERE|ERROR)|io\.github\.siiart\.cryptpacket|Exception" }
        Assert-That "no plugin errors or stack traces in the server log" (-not $bad)
        $bad | Select-Object -First 10 | ForEach-Object { Write-Host "  $_" }
    }
}
finally {
    Stop-Client
    $ErrorActionPreference = "Continue"
    docker compose -f $compose --profile paper --profile bungee --profile backend down -v 2>&1 | Out-Null
    if ($Proxy -eq "velocity") { Write-Utf8 $proxyConfig "require-encryption = false`n" }
    Pop-Location
}

if ($failed -gt 0) { Write-Host "$failed check(s) failed"; exit 1 }
Write-Host "all checks passed"
