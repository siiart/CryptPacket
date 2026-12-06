# Runs the Bukkit (Paper), BungeeCord or Fabric server side against a real server in Docker, with the headless test client.
# Requires Docker Desktop.
#   -Target paper    Paper (or another Bukkit server, see -ServerType) with the Bukkit plugin on port 25568
#   -Target bungee   BungeeCord with the BungeeCord plugin on port 25569, forwarding to a vanilla backend
#   -Target fabric   A Fabric dedicated server with the Fabric mod on port 25568 (-McVersion 1.21.8 or 26.3, with
#                    -Protocol of that version); the Fabric API jar comes from the Gradle cache of a client build
# Both servers run in offline mode: the session server is not involved.
param(
    [ValidateSet("paper", "bungee", "fabric")][string]$Target = "paper",
    [string]$McVersion = "1.21.8",
    # Server software for -Target paper: PAPER, SPIGOT, FOLIA, PURPUR, ... (an itzg/minecraft-server TYPE).
    [string]$ServerType = "PAPER",
    # Protocol number of $McVersion (1.21.8 = 772); the server refuses other versions.
    [int]$Protocol = 772,
    # Instead of the normal checks, start the server so that the plugin cannot hook the connections
    # (-Dcryptpacket.simulateHookFailure=true) and check that it fails closed.
    [switch]$HookFailure,
    # Instead of the normal checks, start the server with configurations the plugin cannot load and check that
    # logins are refused unless the file plainly says that encryption is optional.
    [switch]$BrokenConfig,
    # Instead of the normal checks (-Target paper only): run the server's /reload and check that the plugin
    # disables and enables again without leaving a second interceptor behind.
    [switch]$Reload,
    # -Target bungee only: BungeeCord in online mode. Its session server host name is built in, so the fake session
    # server answers to that name inside the Docker network with a generated certificate that BungeeCord's JVM trusts.
    [switch]$Online,
    # Instead of the normal checks (-Target fabric only): configurations the mod cannot load, and a server whose
    # connections cannot be hooked; the server must stop when encryption is, or may be, required.
    [switch]$FailClosed,
    # The identity algorithms of the server (ml-dsa-65, ed25519, ml-dsa-65+ed25519); the plugin default when empty.
    [string]$Identity = ""
)

$ErrorActionPreference = "Stop"
$root = Split-Path $PSScriptRoot -Parent
$compose = Join-Path $PSScriptRoot "docker\compose.yml"
$client = Join-Path $PSScriptRoot "client\build\install\client\bin\client.bat"
$work = Join-Path $root ".tmp\verify-$Target"
$port = if ($Target -eq "bungee") { 25569 } else { 25568 }
$service = $Target
$profile = $Target
$failed = 0

$onlineValue = if ($Online) { "true" } else { "false" }
$bungeeYml = @"
listeners:
- query_port: 25577
  motd: CryptPacket test
  tab_list: GLOBAL_PING
  query_enabled: false
  proxy_protocol: false
  forced_hosts: {}
  ping_passthrough: false
  priorities:
  - lobby
  bind_local_address: true
  host: 0.0.0.0:25577
  max_players: 10
  tab_size: 60
  force_default_server: true
servers:
  lobby:
    motd: lobby
    address: minecraft:25565
    restricted: false
online_mode: $onlineValue
ip_forward: false
player_limit: -1
timeout: 30000
log_commands: false
"@

function Write-Utf8([string]$path, [string]$text) {
    New-Item -ItemType Directory -Force (Split-Path $path -Parent) | Out-Null
    [IO.File]::WriteAllText($path, $text, (New-Object Text.UTF8Encoding($false)))
}

# Native stderr captured with 2>&1 must not become a terminating error (Windows PowerShell 5.1).
function Get-Logs([string]$name) {
    $ErrorActionPreference = "Continue"
    docker compose -f $compose --profile paper --profile bungee --profile backend --profile fabric logs $name 2>&1 | Out-String
}

function Wait-Log([string]$name, [string]$pattern) {
    for ($i = 0; $i -lt 120; $i++) {
        if ((Get-Logs $name) -match $pattern) { return }
        Start-Sleep -Seconds 3
    }
    throw "$name did not start"
}

# The few settings the checks change, as the TOML file of the Fabric mod (the plugins take them as YAML).
function ConvertTo-Toml([string]$yaml) {
    $ids = @()
    $rest = @()
    foreach ($line in ($yaml -split "`n")) {
        if ($line -match '^\s+- (.+)$') { $ids += '"' + $Matches[1].Trim() + '"' }
        elseif ($line -match '^([a-z-]+): (.+)$') {
            $key = $Matches[1]
            $value = $Matches[2].Trim()
            # -notmatch below overwrites $Matches, so the key is taken first.
            if ($value -notmatch '^(true|false|\d+)$') { $value = '"' + $value + '"' }
            $rest += "$key = $value"
        }
    }
    (@("suites = [" + ($ids -join ", ") + "]") + $rest) -join "`n"
}

# "started" once the server says it is done, "stopped" once it has failed to start (its container has exited).
function Wait-Outcome([string]$name) {
    for ($i = 0; $i -lt 120; $i++) {
        $ErrorActionPreference = "Continue"
        if ((Get-Logs $name) -match "Done \(") { return "started" }
        $state = docker compose -f $compose --profile paper --profile bungee --profile backend --profile fabric ps -a --format "{{.State}}" $name 2>&1 | Out-String
        if ($state -match "exited|dead") { return "stopped" }
        Start-Sleep -Seconds 3
    }
    "timeout"
}

function Start-Server([bool]$require, [string]$configText, [switch]$NoWait) {
    $value = if ($require) { "true" } else { "false" }
    if (-not $configText) {
        $configText = "suites:`n  - noise-nxhfs-25519+mlkem768-chachapoly-sha256`n  - noise-nx-25519-chachapoly-sha256`n  - noise-nx-25519-aesgcm-sha256`nrequire-encryption: $value`n"
    }
    if ($Identity -and $configText -match '^suites:') {
        # Between the suites and require-encryption, where the configuration files have it.
        if ($configText -match '(?m)^require-encryption:') { $configText = $configText -replace '(?m)^require-encryption:', "identity: $Identity`nrequire-encryption:" }
        else { $configText += "identity: $Identity`n" }
    }
    if ($Target -eq "fabric") {
        # -FailClosed passes TOML text directly (it must be able to be invalid TOML).
        $toml = if ($configText -match '^suites:|^require-encryption:') { ConvertTo-Toml $configText } else { $configText }
        Write-Utf8 (Join-Path $work "config\cryptpacket\server.toml") $toml
    }
    else {
        Write-Utf8 (Join-Path $work "plugins\CryptPacket\config.yml") $configText
    }
    $ErrorActionPreference = "Continue"
    docker compose -f $compose --profile paper --profile bungee --profile backend --profile fabric down -v 2>&1 | Out-Null
    if ($Online) { docker compose -f $compose up -d session 2>&1 | Out-Null }
    if ($Target -eq "fabric") {
        $env:FABRIC_VERSION = $McVersion
        docker compose -f $compose --profile fabric up -d fabric 2>&1 | Out-Null
        if (-not $NoWait) { Wait-Log "fabric" "Done \(" }
    }
    elseif ($Target -eq "paper") {
        $env:PAPER_VERSION = $McVersion
        $env:PAPER_TYPE = $ServerType
        docker compose -f $compose --profile paper up -d paper 2>&1 | Out-Null
        Wait-Log "paper" "Done \("
    }
    else {
        $env:MC_VERSION = $McVersion
        docker compose -f $compose --profile backend up -d minecraft 2>&1 | Out-Null
        Wait-Log "minecraft" "Done \("
        docker compose -f $compose --profile bungee up -d bungee 2>&1 | Out-Null
        Wait-Log "bungee" "Listening on"
    }
}

function Invoke-Client([string]$mode, [int]$protocol = $Protocol) {
    $ErrorActionPreference = "Continue"
    # Paper throttles logins from one address (4 s by default).
    Start-Sleep -Seconds 5
    $args = @("localhost", $port, "Tester", $mode, $protocol)
    $output = & $client @args 2>&1 | Out-String
    [pscustomobject]@{ Code = $LASTEXITCODE; Output = $output }
}

# A server list ping: handshake with next state 1, then a status request. Returns the JSON text.
function Get-Status([switch]$NegativeProtocol) {
    $ErrorActionPreference = "Continue"
    $tcp = New-Object Net.Sockets.TcpClient("localhost", $port)
    try {
        $stream = $tcp.GetStream()
        $stream.ReadTimeout = 10000
        $host_ = [Text.Encoding]::UTF8.GetBytes("localhost")
        # Protocol 833, or -1 as most monitoring tools (mc-monitor, mcstatus) send.
        $protocolBytes = if ($NegativeProtocol) { [byte[]]@(0xFF, 0xFF, 0xFF, 0xFF, 0x0F) } else { [byte[]]@(0xC1, 0x06) }
        $body = [byte[]]@(0x00) + $protocolBytes + [byte[]]@($host_.Length) + $host_ + [byte[]]@(0x63, 0xDD, 0x01)
        $bytes = [byte[]]@($body.Length) + $body + [byte[]]@(0x01, 0x00)
        $stream.Write($bytes, 0, $bytes.Length)
        $buffer = New-Object byte[] 8192
        $text = ""
        for ($i = 0; $i -lt 10 -and $text -notmatch "version"; $i++) {
            $read = $stream.Read($buffer, 0, $buffer.Length)
            if ($read -le 0) { break }
            $text += [Text.Encoding]::UTF8.GetString($buffer, 0, $read)
        }
        $text
    }
    finally { $tcp.Dispose() }
}

# The JSON of a status response, or $null when it does not parse.
function Get-StatusJson([switch]$NegativeProtocol) {
    $text = if ($NegativeProtocol) { Get-Status -NegativeProtocol } else { Get-Status }
    try { $text.Substring($text.IndexOf('{')) | ConvertFrom-Json } catch { $null }
}

function Assert-That([string]$name, [bool]$condition) {
    if ($condition) { Write-Host "PASS $name" } else { Write-Host "FAIL $name"; $script:failed++ }
}

Push-Location $root
try {
    $fabricModule = if ($McVersion -like "1.21*") { "mc-1.21" } else { "mc-26" }
    $fabricTask = if ($fabricModule -eq "mc-1.21") { "remapJar" } else { "jar" }
    [string[]]$buildTasks = if ($Target -eq "fabric") { @(":fabric:${fabricModule}:$fabricTask") } else { @(":bukkit:jar", ":bungee:jar") }
    gradle @buildTasks :integration:client:installDist --console=plain -q
    if ($LASTEXITCODE -ne 0) { throw "build failed" }
    Remove-Item $work -Recurse -Force -ErrorAction SilentlyContinue
    New-Item -ItemType Directory -Force (Join-Path $work "plugins") | Out-Null
    if ($Target -eq "fabric") {
        $mods = Join-Path $work "mods"
        New-Item -ItemType Directory -Force $mods | Out-Null
        Copy-Item (Get-ChildItem (Join-Path $root "fabric\$fabricModule\build\libs") -Filter "cryptpacket-fabric-*.jar" |
            Where-Object { $_.Name -notmatch "sources|dev" } | Select-Object -First 1).FullName $mods
        $api = Get-ChildItem (Join-Path $HOME ".gradle\caches\modules-2\files-2.1\net.fabricmc.fabric-api\fabric-api") -Recurse -Filter "fabric-api-*+$McVersion.jar" |
            Select-Object -First 1
        if (-not $api) { throw "no Fabric API jar for $McVersion in the Gradle cache; run a client build of that version first" }
        Copy-Item $api.FullName $mods
        $env:FABRIC_MODS_DIR = $mods
        $env:FABRIC_CONFIG_DIR = Join-Path $work "config"
    }
    else {
        $jar = if ($Target -eq "paper") { "bukkit\build\libs\cryptpacket-bukkit-1.0.0.jar" } else { "bungee\build\libs\cryptpacket-bungee-1.0.0.jar" }
        Copy-Item (Join-Path $root $jar) (Join-Path $work "plugins")
        $key = if ($Target -eq "paper") { "PAPER_PLUGINS_DIR" } else { "BUNGEE_PLUGINS_DIR" }
        Set-Item "env:$key" (Join-Path $work "plugins")
    }
    if ($Target -eq "bungee") {
        Write-Utf8 (Join-Path $work "bungee-config\config.yml") $bungeeYml
        $env:BUNGEE_CONFIG_DIR = Join-Path $work "bungee-config"
    }
    if ($Online) {
        if ($Target -ne "bungee") { throw "-Online needs -Target bungee" }
        $certs = Join-Path $work "certs"
        New-Item -ItemType Directory -Force $certs | Out-Null
        # openssl and keytool report progress on stderr, which Windows PowerShell 5.1 turns into errors.
        $ErrorActionPreference = "Continue"
        $openssl = (Get-Command openssl -ErrorAction SilentlyContinue).Source
        if (-not $openssl) { $openssl = "C:\Program Files\Git\mingw64\bin\openssl.exe" }
        & $openssl req -x509 -newkey rsa:2048 -nodes -days 2 -keyout (Join-Path $certs "key.pem") `
            -out (Join-Path $certs "cert.pem") -subj "/CN=sessionserver.mojang.com" `
            -addext "subjectAltName=DNS:sessionserver.mojang.com" 2>&1 | Out-Null
        keytool -importcert -noprompt -alias session -file (Join-Path $certs "cert.pem") `
            -keystore (Join-Path $certs "trust.jks") -storepass changeit 2>&1 | Out-Null
        $ErrorActionPreference = "Stop"
        if (-not (Test-Path (Join-Path $certs "trust.jks"))) { throw "could not create the trust store" }
        $env:SESSION_CERTS_DIR = $certs
        $env:BUNGEE_TRUST_DIR = $certs
        $env:BUNGEE_JVM_OPTS = "-Djavax.net.ssl.trustStore=/trust/trust.jks -Djavax.net.ssl.trustStorePassword=changeit"
    }

    if ($Reload) {
        if ($Target -ne "paper") { throw "-Reload needs -Target paper" }
        Start-Server $false
        $r = Invoke-Client "cryptpacket"
        Assert-That "before the reload: cryptpacket client upgrades" ($r.Code -eq 0 -and $r.Output -match "record_layer=true")
        $ErrorActionPreference = "Continue"
        $rcon = docker compose -f $compose --profile paper exec -T paper rcon-cli "bukkit:reload confirm" 2>&1 | Out-String
        $ErrorActionPreference = "Stop"
        for ($i = 0; $i -lt 40 -and ([regex]::Matches((Get-Logs $service), "Enabling CryptPacket")).Count -lt 2; $i++) {
            Start-Sleep -Seconds 3
        }
        $logs = Get-Logs $service
        Assert-That "the plugin disabled and enabled again" (
            ([regex]::Matches($logs, "Disabling CryptPacket")).Count -ge 1 -and
            ([regex]::Matches($logs, "Enabling CryptPacket")).Count -ge 2)
        $r = Invoke-Client "cryptpacket"
        Assert-That "after the reload: cryptpacket client upgrades" ($r.Code -eq 0 -and $r.Output -match "record_layer=true")
        $r = Invoke-Client "vanilla"
        Assert-That "after the reload: vanilla client continues" ($r.Code -eq 0 -and $r.Output -match "record_layer=false")
        $r = Invoke-Client "inject"
        Assert-That "after the reload: injected plaintext is refused" ($r.Code -ne 0 -and $r.Output -notmatch "LOGIN_SUCCESS")
        Assert-That "after the reload: the server list ping still works" ((Get-Status) -match '"version"')
        $logs = Get-Logs $service
        $bad = $logs -split "`n" | Where-Object { $_ -match "\[CryptPacket\].*(WARN|SEVERE|ERROR)|io\.github\.siiart\.cryptpacket|Exception" }
        Assert-That "no plugin errors or stack traces in the log" (-not $bad)
        $bad | Select-Object -First 10 | ForEach-Object { Write-Host "  $_" }
    }
    elseif ($FailClosed) {
        if ($Target -ne "fabric") { throw "-FailClosed needs -Target fabric" }
        # name, TOML text, whether the server must stop
        $cases = @(
            @("bad suite id, required", "suites = [`"Bad Id`"]`nrequire-encryption = true`n", $true),
            @("not a boolean", "require-encryption = `"true`"`n", $true),
            @("syntax error", "require-encryption = true`nsuites = [`n", $true),
            @("bad suite id, optional", "suites = [`"Bad Id`"]`nrequire-encryption = false`n", $false)
        )
        foreach ($case in $cases) {
            $name, $text, $stops = $case
            Start-Server $true $text -NoWait
            $outcome = Wait-Outcome "fabric"
            if ($stops) {
                Assert-That "${name}: the server stops" ($outcome -eq "stopped" -and (Get-Logs "fabric") -match "so the server stops")
            }
            else {
                Assert-That "${name}: the server starts and the log says the mod is disabled" `
                    ($outcome -eq "started" -and (Get-Logs "fabric") -match "CryptPacket is disabled")
                $r = Invoke-Client "vanilla"
                Assert-That "${name}: logins continue" ($r.Code -eq 0 -and $r.Output -match "LOGIN_SUCCESS")
            }
        }
        $env:FABRIC_JVM_OPTS = "-Dcryptpacket.simulateHookFailure=true"
        Start-Server $true $null -NoWait
        Assert-That "hook failure, required: the server stops" ((Wait-Outcome "fabric") -eq "stopped" -and (Get-Logs "fabric") -match "Cannot hook")
        Start-Server $false $null -NoWait
        Assert-That "hook failure, optional: the server starts" ((Wait-Outcome "fabric") -eq "started" -and (Get-Logs "fabric") -match "Cannot hook")
        $r = Invoke-Client "cryptpacket"
        Assert-That "hook failure, optional: a cryptpacket client falls back to vanilla and joins" `
            ($r.Code -eq 0 -and $r.Output -match "LOGIN_SUCCESS" -and $r.Output -match "record_layer=false")
        Assert-That "hook failure, optional: the server list ping still works" ((Get-Status) -match '"version"')
    }
    elseif ($BrokenConfig) {
        if ($Target -eq "fabric") { throw "-BrokenConfig does not apply to -Target fabric; use -FailClosed" }
        # name, config text, whether logins must be refused
        $cases = @(
            @("bad suite id, required", "suites:`n  - Bad Id`nrequire-encryption: true`n", $true),
            @("not a boolean", "require-encryption: `"true`"`n", $true),
            @("syntax error", "require-encryption: true`nsuites: [`n", $true),
            @("bad suite id, optional", "suites:`n  - Bad Id`nrequire-encryption: false`n", $false)
        )
        foreach ($case in $cases) {
            $name, $text, $refused = $case
            Start-Server $true $text
            $r = Invoke-Client "vanilla"
            if ($refused) {
                Assert-That "${name}: a client without the mod is refused" `
                    ($r.Code -ne 0 -and $r.Output -notmatch "LOGIN_SUCCESS" -and $r.Output -match "could not enable CryptPacket")
                $r = Invoke-Client "cryptpacket"
                Assert-That "${name}: a client with the mod is refused" ($r.Code -ne 0 -and $r.Output -notmatch "LOGIN_SUCCESS")
            }
            else {
                Assert-That "${name}: logins continue" ($r.Code -eq 0 -and $r.Output -match "LOGIN_SUCCESS")
            }
            Assert-That "${name}: the log says the plugin is disabled" ((Get-Logs $service) -match "CryptPacket is disabled")
            Assert-That "${name}: the server list ping still works" ((Get-Status) -match '"version"')
        }
    }
    elseif ($HookFailure) {
        if ($Target -eq "fabric") { throw "-HookFailure does not apply to -Target fabric; use -FailClosed" }
        $env:PAPER_JVM_OPTS = "-Dcryptpacket.simulateHookFailure=true"
        $env:BUNGEE_JVM_OPTS = "-Dcryptpacket.simulateHookFailure=true"

        Start-Server $false
        $logs = Get-Logs $service
        Assert-That "optional: the failure is logged" ($logs -match "Cannot hook" -and $logs -match "continuing without encryption")
        $r = Invoke-Client "cryptpacket"
        Assert-That "optional: cryptpacket client falls back to vanilla and joins" `
            ($r.Code -eq 0 -and $r.Output -match "LOGIN_SUCCESS" -and $r.Output -match "record_layer=false")
        $r = Invoke-Client "vanilla"
        Assert-That "optional: vanilla client joins" ($r.Code -eq 0 -and $r.Output -match "LOGIN_SUCCESS")
        Assert-That "optional: the server list ping still works" ((Get-Status) -match '"version"')

        Start-Server $true
        $logs = Get-Logs $service
        Assert-That "required: the failure is logged" ($logs -match "Cannot hook" -and $logs -match "Logins are refused")
        $r = Invoke-Client "cryptpacket"
        Assert-That "required: cryptpacket client is refused" `
            ($r.Code -ne 0 -and $r.Output -notmatch "LOGIN_SUCCESS" -and $r.Output -match "could not enable CryptPacket")
        $r = Invoke-Client "vanilla"
        Assert-That "required: vanilla client is refused" `
            ($r.Code -ne 0 -and $r.Output -notmatch "LOGIN_SUCCESS" -and $r.Output -match "could not enable CryptPacket")
        Assert-That "required: the server list ping still works" ((Get-Status) -match '"version"')
    }
    else {
    Start-Server $false
    $r = Invoke-Client "cryptpacket"
    Assert-That "optional: cryptpacket client upgrades" ($r.Code -eq 0 -and $r.Output -match "record_layer=true")
    Assert-That "optional: the post-quantum hybrid suite is negotiated" ($r.Output -match "suite=noise-nxhfs-25519\+mlkem768-chachapoly-sha256")
    $r = Invoke-Client "vanilla"
    Assert-That "optional: vanilla client continues" ($r.Code -eq 0 -and $r.Output -match "LOGIN_SUCCESS" -and $r.Output -match "record_layer=false")
    if ($Online) {
        Assert-That "online: the session server authenticated the player" ((Get-Logs "session") -match "hasJoined Tester")
    }
    $r = Invoke-Client "inject"
    Assert-That "optional: injected plaintext is refused" ($r.Code -ne 0 -and $r.Output -notmatch "LOGIN_SUCCESS")
    $r = Invoke-Client "vanilla" 340
    Assert-That "optional: a client older than 1.13 is not refused by CryptPacket" ($r.Output -notmatch "requires CryptPacket|could not secure")
    Assert-That "optional: the server list ping still works" ((Get-Status) -match '"version"')
    $logs = Get-Logs $service
    $fingerprint = [regex]::Match($logs, "key fingerprint (SHA256:\S+)").Groups[1].Value
    $status = Get-StatusJson
    Assert-That "optional: the server list ping names the key once, as the log does" `
        ($status -and $fingerprint -and @($status.cryptpacket.keys).Count -eq 1 -and $status.cryptpacket.keys[0] -eq $fingerprint -and $status.version.name)
    Assert-That "startup logs the key fingerprint" ($logs -match "key fingerprint SHA256:")
    Assert-That "no plugin errors in the log" ($logs -notmatch "CryptPacket is disabled|Cannot hook")

    Start-Server $true
    $r = Invoke-Client "cryptpacket"
    Assert-That "required: cryptpacket client upgrades" ($r.Code -eq 0 -and $r.Output -match "record_layer=true")
    $r = Invoke-Client "vanilla"
    Assert-That "required: vanilla client is disconnected with the reason" `
        ($r.Code -ne 0 -and $r.Output -notmatch "LOGIN_SUCCESS" -and $r.Output -match "DISCONNECT .*requires CryptPacket encryption")
    $r = Invoke-Client "vanilla" 340
    Assert-That "required: a client older than 1.13 is disconnected with the reason" `
        ($r.Code -ne 0 -and $r.Output -notmatch "LOGIN_SUCCESS" -and $r.Output -match "requires CryptPacket encryption")
    $r = Invoke-Client "inject"
    Assert-That "required: injected plaintext is refused" ($r.Code -ne 0 -and $r.Output -notmatch "LOGIN_SUCCESS")
    $r = Invoke-Client "padded"
    Assert-That "required: a handshake that starts like a legacy ping does not get in" ($r.Code -ne 0 -and $r.Output -notmatch "LOGIN_SUCCESS")
    Assert-That "required: the server list ping still works" ((Get-Status) -match '"version"')
    # One ping for both checks: BungeeCord throttles connections that follow each other closely.
    Assert-That "required: a monitoring ping with protocol -1 still works" ($status -and $status.version.name)
    Assert-That "required: the ping of a monitoring tool carries the key too" ($status -and @($status.cryptpacket.keys).Count -eq 1)

    # Turned off, the ping is the server's own.
    Start-Server $false "suites:`n  - noise-nx-25519-chachapoly-sha256`nrequire-encryption: false`nshow-in-server-list: false`n"
    $status = Get-StatusJson
    Assert-That "hidden: the server list ping carries no mark" ($status -and $status.version.name -and -not $status.cryptpacket)
    $r = Invoke-Client "cryptpacket"
    Assert-That "hidden: encryption still works" ($r.Code -eq 0 -and $r.Output -match "record_layer=true")
    }
}
finally {
    $ErrorActionPreference = "Continue"
    docker compose -f $compose --profile paper --profile bungee --profile backend --profile fabric down -v 2>&1 | Out-Null
    Pop-Location
}

if ($failed -gt 0) { Write-Host "$failed check(s) failed"; exit 1 }
Write-Host "all checks passed"
