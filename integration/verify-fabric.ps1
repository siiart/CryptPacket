# Runs the CryptPacket Fabric client (dev harness) against the Docker stack and checks each scenario.
# Requires Docker Desktop. Takes several minutes; the client window may be minimized.
# Without -McVersion, client and backend run 26.3, or 1.21.8 for :fabric:mc-1.21.
#   -Project :fabric:mc-1.21 -McVersion 1.21.1      the 1.21.x adapter on a 1.21.1 dev client (backend 1.21.1)
#   -Task runProductionClient -GradleArgs '-PprodJar=<jar>'   a prebuilt (intermediary) jar on a real launcher
param(
    [int]$ScenarioTimeoutSeconds = 300,
    [string]$Project = ":fabric:mc-26",
    [string]$McVersion = "",
    [string]$Task = "runClient",
    [string[]]$GradleArgs = @()
)

$ErrorActionPreference = "Stop"
$root = Split-Path $PSScriptRoot -Parent
$compose = Join-Path $PSScriptRoot "docker\compose.yml"
# PROXY_DIR selects another proxy directory (e.g. proxy-v3 with VELOCITY_VERSION=3.4.0-SNAPSHOT for Velocity 3.x).
$proxyDir = if ($env:PROXY_DIR) { $env:PROXY_DIR } else { "proxy" }
$pluginDir = Join-Path $PSScriptRoot "docker\$proxyDir\plugins\cryptpacket"
# The client and the backend must run the same version; a dev client's own default is the oldest of its project.
if (-not $McVersion) { $McVersion = if ($Project -like "*mc-1.21") { "1.21.8" } else { "26.3" } }
$work = Join-Path $root ".tmp\fabric-verify-$($Project.Split(':')[-1])-$McVersion-$Task"
$env:MC_VERSION = $McVersion
# The up-front build compiles against the project's default version; -Pmc only applies to the launched task.
$runArgs = @("-Pmc=$McVersion") + $GradleArgs
$failed = 0
$cpEvent = "event=(downgrade_refused|handshake_failed|approval_offered|blocked)"

function Write-Utf8([string]$path, [string]$text) {
    New-Item -ItemType Directory -Force (Split-Path $path -Parent) | Out-Null
    [IO.File]::WriteAllText($path, $text, (New-Object Text.UTF8Encoding($false)))
}

# Native stderr captured with 2>&1 must not become a terminating error (Windows PowerShell 5.1).
function Get-Logs([string]$service) {
    $ErrorActionPreference = "Continue"
    docker compose -f $compose logs $service 2>&1 | Out-String
}

function Wait-Log([string]$service, [string]$pattern) {
    for ($i = 0; $i -lt 100; $i++) {
        if ((Get-Logs $service) -match $pattern) { return }
        Start-Sleep -Seconds 3
    }
    throw "$service did not start"
}

function Start-Proxy {
    $ErrorActionPreference = "Continue"
    docker compose -f $compose up -d --force-recreate velocity 2>&1 | Out-Null
    Wait-Log "velocity" "Done \("
}

function Get-JoinCount {
    ([regex]::Matches((Get-Logs "session"), "join /session/minecraft/join")).Count
}

function Stop-Client {
    Get-CimInstance Win32_Process -Filter "Name = 'java.exe' OR Name = 'javaw.exe'" |
        Where-Object { $_.CommandLine -match "net\.fabricmc\.devlaunchinjector|KnotClient" } |
        ForEach-Object { Stop-Process -Id $_.ProcessId -Force -ErrorAction SilentlyContinue }
}

function Wait-ClientLog([string]$log, [string]$pattern, [int]$count) {
    for ($i = 0; $i -lt $ScenarioTimeoutSeconds; $i++) {
        $text = "$(Get-Content $log -Raw -ErrorAction SilentlyContinue)"
        if ([regex]::Matches($text, $pattern).Count -ge $count) { return }
        Start-Sleep -Seconds 1
    }
    Write-Host "  the client log did not show $pattern $count time(s)"
}

# $during runs while the client is open (it needs keepOpen) and gets the log file; the client is stopped after it.
function Invoke-Scenario([string]$name, [string]$target, [string]$configDir, [string[]]$extra = @(),
    [scriptblock]$during = $null) {
    $ErrorActionPreference = "Continue"
    Stop-Client
    $log = Join-Path $work "$name.log"
    $gradleArgs = @("${Project}:$Task", "--console=plain", "`"-Dcryptpacket.autoconnect=$target`"",
        "`"-Dcryptpacket.configDir=$configDir`"") + $runArgs + $extra
    $command = "gradle " + ($gradleArgs -join " ") + " > `"$log`" 2>&1"
    $process = Start-Process -FilePath "cmd.exe" -ArgumentList "/c", $command -WindowStyle Hidden -PassThru
    if ($during) {
        & $during $log
        Stop-Client
    }
    if (-not $process.WaitForExit($ScenarioTimeoutSeconds * 1000)) {
        Write-Host "  $name timed out after $ScenarioTimeoutSeconds s"
        Stop-Client
        & taskkill /T /F /PID $process.Id 2>&1 | Out-Null
    }
    Stop-Client
    $out = Get-Content $log -Raw
    $out -split "`r?`n" | Where-Object { $_ -match "CRYPTPACKET_RESULT|event=" } |
        ForEach-Object { Write-Host "  [$name] $($_.Trim())" }
    $out
}

function Assert-That([string]$name, [bool]$condition) {
    if ($condition) { Write-Host "PASS $name" } else { Write-Host "FAIL $name"; $script:failed++ }
}

Push-Location $root
try {
    Remove-Item $work -Recurse -Force -ErrorAction SilentlyContinue
    New-Item -ItemType Directory -Force $work | Out-Null
    gradle :velocity:jar "${Project}:build" @GradleArgs --console=plain -q
    if ($LASTEXITCODE -ne 0) { throw "build failed" }

    Write-Utf8 (Join-Path $pluginDir "config.toml") "require-encryption = false`n"
    Remove-Item (Join-Path $pluginDir "keys") -Recurse -Force -ErrorAction SilentlyContinue
    & { $ErrorActionPreference = "Continue"; docker compose -f $compose --profile backend up -d session minecraft 2>&1 | Out-Null }
    Wait-Log "minecraft" "Done \("
    Start-Proxy

    $cfg = Join-Path $work "cfg-main"
    $joins = Get-JoinCount
    $out = Invoke-Scenario "first-connect" "localhost:25565" $cfg
    Assert-That "first connect pins and encrypts" ($out -match "record_layer=true" -and $out -match "play_joined")
    $trustFile = Join-Path $cfg "cryptpacket\trust.json"
    Assert-That "trust file records the server" ((Test-Path $trustFile) -and (Get-Content $trustFile -Raw) -match '"localhost:25565"')
    Assert-That "the post-quantum hybrid suite is negotiated by default" ((Get-Content $trustFile -Raw) -match "noise-nxhfs-25519\+mlkem768-chachapoly-sha256")
    Assert-That "first connect performs the Mojang join inside the layer" ((Get-JoinCount) -gt $joins)

    $out = Invoke-Scenario "reconnect" "localhost:25565" $cfg
    Assert-That "reconnect to the pinned server works" ($out -match "record_layer=true" -and $out -match "play_joined" -and $out -notmatch $cpEvent)

    # A server that adds a suite keeps its identity key, so a client that pinned it connects without asking.
    $cfgUpgrade = Join-Path $work "cfg-upgrade"
    $upgradeTrust = Join-Path $cfgUpgrade "cryptpacket\trust.json"
    Write-Utf8 (Join-Path $pluginDir "config.toml") "suites = [`"noise-nx-25519-chachapoly-sha256`"]`n"
    Start-Proxy
    $out = Invoke-Scenario "before-new-suite" "localhost:25565" $cfgUpgrade
    Assert-That "the classical suite pins the server key" ($out -match "record_layer=true" -and (Get-Content $upgradeTrust -Raw) -notmatch "mlkem768")
    Write-Utf8 (Join-Path $pluginDir "config.toml") "require-encryption = false`n"
    Start-Proxy
    $out = Invoke-Scenario "after-new-suite" "localhost:25565" $cfgUpgrade
    Assert-That "a new suite with the same key is accepted without approval" ($out -match "record_layer=true" -and $out -match "play_joined" -and $out -notmatch $cpEvent -and (Get-Content $upgradeTrust -Raw) -match "mlkem768")

    # The default server config lists ML-KEM-1024 last, so a client that turned the other key exchanges off gets it.
    $cfgLargest = Join-Path $work "cfg-largest"
    Write-Utf8 (Join-Path $cfgLargest "cryptpacket.json") '{"suites":["noise-nxhfs-25519+mlkem1024-chachapoly-sha256","noise-nxhfs-25519+mlkem1024-aesgcm-sha256"]}'
    $out = Invoke-Scenario "only-1024" "localhost:25565" $cfgLargest
    Assert-That "a client that accepts only ML-KEM-1024 gets it from a default server" ($out -match "record_layer=true" -and $out -match "play_joined" -and $out -notmatch $cpEvent -and (Get-Content (Join-Path $cfgLargest "cryptpacket\trust.json") -Raw) -match "mlkem1024")

    # A server may also offer ML-KEM-1024 alone; the client accepts it as installed.
    $cfg1024 = Join-Path $work "cfg-1024"
    Write-Utf8 (Join-Path $pluginDir "config.toml") "suites = [`"noise-nxhfs-25519+mlkem1024-chachapoly-sha256`"]`n"
    Start-Proxy
    $out = Invoke-Scenario "mlkem1024" "localhost:25565" $cfg1024
    Assert-That "a server that chose ML-KEM-1024 is accepted by default" ($out -match "record_layer=true" -and $out -match "play_joined" -and $out -notmatch $cpEvent -and (Get-Content (Join-Path $cfg1024 "cryptpacket\trust.json") -Raw) -match "mlkem1024")
    Write-Utf8 (Join-Path $pluginDir "config.toml") "require-encryption = false`n"
    Start-Proxy

    $out = Invoke-Scenario "vanilla-server" "localhost:25567" (Join-Path $work "cfg-vanilla")
    Assert-That "non-CryptPacket server works without a layer" ($out -match "record_layer=false" -and $out -match "play_joined" -and $out -notmatch $cpEvent)

    # A transfer keeps the sender's server-list entry, but the key belongs to the address the player is sent to.
    $transfer = {
        param($log)
        Wait-ClientLog $log "CRYPTPACKET_RESULT play_joined" 1
        & { $ErrorActionPreference = "Continue"
            docker compose -f $compose exec -T minecraft rcon-cli transfer localhost 25567 "@a" 2>&1 | Out-Null }
        Wait-ClientLog $log "CRYPTPACKET_RESULT play_joined|event=downgrade_refused" 2
        Start-Sleep -Seconds 3
    }
    $keepOpen = @("-Dcryptpacket.keepOpen=true")
    $out = Invoke-Scenario "transfer" "localhost:25565" (Join-Path $work "cfg-transfer") $keepOpen $transfer
    Assert-That "a transfer to another server is not held to the sender's key" ([regex]::Matches($out, "CRYPTPACKET_RESULT play_joined").Count -eq 2 -and $out -notmatch $cpEvent)
    $cfgTransferPinned = Join-Path $work "cfg-transfer-pinned"
    Write-Utf8 (Join-Path $cfgTransferPinned "cryptpacket\trust.json") '{"version":1,"servers":{"localhost:25567":{"noise-nx-25519-chachapoly-sha256":"SHA256:bogus"}}}'
    $out = Invoke-Scenario "transfer-pinned" "localhost:25565" $cfgTransferPinned $keepOpen $transfer
    Assert-That "a transfer is held to the pin of the address it names" ($out -match "event=downgrade_refused server=localhost:25567" -and $out -notmatch "server=localhost:25565")

    $cfgDowngrade = Join-Path $work "cfg-downgrade"
    Write-Utf8 (Join-Path $cfgDowngrade "cryptpacket\trust.json") '{"version":1,"servers":{"localhost:25567":{"noise-nx-25519-chachapoly-sha256":"SHA256:bogus"}}}'
    $out = Invoke-Scenario "downgrade" "localhost:25567" $cfgDowngrade
    Assert-That "pinned server without encryption is refused" ($out -match "event=downgrade_refused server=localhost:25567" -and $out -notmatch "play_joined")

    # From the disconnect screen the player may join without encryption; declining the warning changes nothing, and
    # a join that succeeded is remembered.
    $once = @("-Dcryptpacket.allowOnce=true", "-Dcryptpacket.keepOpen=true")
    $out = Invoke-Scenario "allow-once" "localhost:25567" $cfgDowngrade $once
    Assert-That "a pinned server without encryption can be allowed" ($out -match "once once-3-refused" -and $out -match "event=unencrypted_accepted server=localhost:25567" -and $out -match "once joined record_layer=false")
    $downgradeTrust = Get-Content (Join-Path $cfgDowngrade "cryptpacket\trust.json") -Raw
    Assert-That "the next connection joins without asking and the pin is kept" ($out -match "event=plaintext_remembered server=localhost:25567" -and $out -match "once left button=false" -and $out -match "once joined_again record_layer=false" -and $downgradeTrust -match "SHA256:bogus" -and $downgradeTrust -match '"plaintext"')

    # Turned off in the settings, the client behaves as without the mod, even toward a pinned server.
    $cfgOff = Join-Path $work "cfg-off"
    Write-Utf8 (Join-Path $cfgOff "cryptpacket.json") '{"enabled":false}'
    Write-Utf8 (Join-Path $cfgOff "cryptpacket\trust.json") '{"version":1,"servers":{"localhost:25567":{"noise-nx-25519-chachapoly-sha256":"SHA256:bogus"}}}'
    $out = Invoke-Scenario "turned-off" "localhost:25565" $cfgOff
    Assert-That "turned off in the settings, the client connects without the layer" ($out -match "record_layer=false" -and $out -match "play_joined" -and $out -notmatch $cpEvent)
    $out = Invoke-Scenario "turned-off-pinned" "localhost:25567" $cfgOff
    Assert-That "turned off in the settings, a pinned server is not refused" ($out -match "play_joined" -and $out -notmatch $cpEvent)

    # A server that offers only suites the player turned off is refused, never joined in plaintext.
    $cfgSuites = Join-Path $work "cfg-suites"
    Write-Utf8 (Join-Path $cfgSuites "cryptpacket.json") '{"suites":["noise-nx-25519-chachapoly-sha256"]}'
    Write-Utf8 (Join-Path $pluginDir "config.toml") "suites = [`"noise-nxhfs-25519+mlkem768-chachapoly-sha256`"]`n"
    Start-Proxy
    $out = Invoke-Scenario "suite-turned-off" "localhost:25565" $cfgSuites
    Assert-That "a server offering only turned-off suites is refused" ($out -match "event=handshake_failed reason=SUITE_DISABLED" -and $out -notmatch "play_joined")
    Write-Utf8 (Join-Path $pluginDir "config.toml") "require-encryption = false`n"
    Start-Proxy

    $out = Invoke-Scenario "disabled" "localhost:25565" (Join-Path $work "cfg-disabled") @("-Dcryptpacket.disabled=true")
    Assert-That "client without the handshake falls back" ($out -match "CRYPTPACKET_RESULT disabled" -and $out -match "record_layer=false" -and $out -match "play_joined")

    # Unreadable trust data blocks connections, except to this machine itself.
    $cfgBroken = Join-Path $work "cfg-broken"
    Write-Utf8 (Join-Path $cfgBroken "cryptpacket\trust.json") "{ not json"
    $out = Invoke-Scenario "blocked-loopback" "localhost:25565" $cfgBroken
    Assert-That "loopback connects without encryption when trust data is unreadable" ($out -match "event=blocked_local_passthrough" -and $out -match "record_layer=false" -and $out -match "play_joined")
    $lan = [Net.Dns]::GetHostAddresses([Net.Dns]::GetHostName()) |
        Where-Object { $_.AddressFamily -eq "InterNetwork" -and -not [Net.IPAddress]::IsLoopback($_) } |
        Select-Object -First 1
    if ($lan) {
        $out = Invoke-Scenario "blocked-lan" "$($lan.IPAddressToString):25565" $cfgBroken
        Assert-That "a non-loopback address is refused when trust data is unreadable" ($out -match "disconnected approval_button=false reason=.*CryptPacket: cannot read" -and $out -notmatch "play_joined")
    }
    else {
        Write-Host "SKIP blocked-lan (no non-loopback IPv4 address)"
    }

    # An invalid suite list disables the plugin: the proxy then sends a plain Encryption Request.
    Write-Utf8 (Join-Path $pluginDir "config.toml") "suites = []`n"
    Start-Proxy
    Assert-That "proxy runs without the CryptPacket layer" ((Get-Logs "velocity") -match "CryptPacket is disabled")
    $joins = Get-JoinCount
    $out = Invoke-Scenario "hello-guard" "localhost:25565" $cfg
    $joinsAfter = Get-JoinCount
    Write-Host "  [hello-guard] Mojang joins before=$joins after=$joinsAfter"
    Assert-That "downgrade is refused before the Mojang join" ($out -match "event=downgrade_refused server=localhost:25565" -and $out -notmatch "login_finished" -and $out -notmatch "play_joined" -and $joinsAfter -eq $joins)
    $out = Invoke-Scenario "allow-once-online" "localhost:25565" $cfg $once
    Assert-That "allowing also passes the check made before the Mojang join" ($out -match "once joined record_layer=false" -and $out -match "once joined_again record_layer=false" -and (Get-JoinCount) -gt $joinsAfter)

    # The same key comes back: encryption resumes without asking, and the remembered choice is dropped.
    Write-Utf8 (Join-Path $pluginDir "config.toml") "require-encryption = false`n"
    Start-Proxy
    $out = Invoke-Scenario "encrypts-again" "localhost:25565" $cfg
    Assert-That "a server that encrypts again is protected again" ($out -match "event=plaintext_forgotten server=localhost:25565" -and $out -match "record_layer=true" -and $out -match "play_joined" -and $out -notmatch $cpEvent -and (Get-Content $trustFile -Raw) -notmatch '"plaintext"')

    Remove-Item (Join-Path $pluginDir "keys") -Recurse -Force
    Start-Proxy
    # An offer to trust a new key belongs to the refusal that made it, and a failure to save it must not crash.
    $approval = @("-Dcryptpacket.approvalTest=true", "-Dcryptpacket.keepOpen=true", "-Dcryptpacket.pin=localhost:25565")
    $out = Invoke-Scenario "approval" "localhost:25565" (Join-Path $work "cfg-approval") $approval
    Assert-That "an unrelated disconnect screen does not offer the new key" ($out -match "approval refused widgets=.*Trust the new key" -and $out -match "approval unrelated widgets=(?!.*Trust the new key)" -and $out -match "approval refused_again widgets=.*has changed.*Trust the new key")
    Assert-That "a key that cannot be saved can be approved again" ($out -match "event=approval_not_saved" -and $out -match "approval not_saved widgets=.*Could not save the key - see the log(?! \(inactive\))" -and $out -match "event=approval_accepted" -and $out -match "approval joined record_layer=true")

    $joins = Get-JoinCount
    $out = Invoke-Scenario "key-changed" "localhost:25565" $cfg
    Assert-That "a changed key is refused with approval offered" ($out -match "event=handshake_failed reason=KEY_CHANGED" -and $out -match "event=approval_offered server=localhost:25565" -and $out -match "approval_button=true" -and $out -notmatch "play_joined" -and (Get-JoinCount) -eq $joins)

    # A client that cannot encrypt must be told why when the proxy requires encryption.
    Write-Utf8 (Join-Path $pluginDir "config.toml") "require-encryption = true`n"
    Start-Proxy
    $out = Invoke-Scenario "required-without-mod" "localhost:25565" (Join-Path $work "cfg-required") @("-Dcryptpacket.disabled=true")
    Assert-That "a client without the handshake is told why it was refused" ($out -match "disconnected approval_button=false reason=.*requires CryptPacket encryption" -and $out -notmatch "play_joined")
}
finally {
    Stop-Client
    & { $ErrorActionPreference = "Continue"; docker compose -f $compose --profile backend down 2>&1 | Out-Null }
    Pop-Location
}

if ($failed -gt 0) { Write-Host "$failed check(s) failed"; exit 1 }
Write-Host "all checks passed"
