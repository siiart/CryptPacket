# Quick check per Minecraft version against the Docker stack (requires Docker Desktop). Much shorter than verify-fabric.ps1.
#   -Mode mod      the CryptPacket client starts, encrypts and joins the world (production-like runtime, harness build)
#   -Mode vanilla  a client without any mod joins through the proxy (the vanilla fallback)
# Each version launches a real client and a matching backend server; expect a few minutes per version.
param(
    [string[]]$Versions = @("1.21", "1.21.1", "1.21.2", "1.21.3", "1.21.4", "1.21.5", "1.21.6", "1.21.7", "1.21.8",
        "1.21.9", "1.21.10", "1.21.11", "26.1", "26.1.1", "26.1.2", "26.2", "26.3"),
    [ValidateSet("mod", "vanilla")][string]$Mode = "mod",
    [int]$TimeoutSeconds = 360
)

$ErrorActionPreference = "Stop"
# powershell -File passes "a","b" as one string "a,b".
$Versions = @($Versions | ForEach-Object { $_ -split "," } | Where-Object { $_ })
$root = Split-Path $PSScriptRoot -Parent
$compose = Join-Path $PSScriptRoot "docker\compose.yml"
$proxyDir = if ($env:PROXY_DIR) { $env:PROXY_DIR } else { "proxy" }
$pluginDir = Join-Path $PSScriptRoot "docker\$proxyDir\plugins\cryptpacket"
$work = Join-Path $root ".tmp\smoke-$Mode"
$results = [ordered]@{}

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

function Stop-Client {
    Get-CimInstance Win32_Process -Filter "Name = 'java.exe' OR Name = 'javaw.exe'" |
        Where-Object { $_.CommandLine -match "net\.fabricmc\.devlaunchinjector|KnotClient" } |
        ForEach-Object { Stop-Process -Id $_.ProcessId -Force -ErrorAction SilentlyContinue }
}

function Get-Project([string]$version) { if ($version -like "26.*") { ":fabric:mc-26" } else { ":fabric:mc-1.21" } }

# Builds the harness jar of one family (verification only; never distribute) and keeps a copy that later builds cannot overwrite.
function Build-HarnessJar([string]$project) {
    $ErrorActionPreference = "Continue"
    $task = if ($project -eq ":fabric:mc-26") { "jar" } else { "remapJar" }
    gradle "${project}:$task" "-PwithHarness=true" --console=plain -q
    if ($LASTEXITCODE -ne 0) { throw "build failed: $project" }
    $libs = Join-Path $root ("fabric\" + ($project -replace "^:fabric:", "") + "\build\libs")
    $jar = Get-ChildItem $libs -Filter "cryptpacket-fabric-*.jar" | Where-Object { $_.Name -notmatch "sources|dev" } |
        Sort-Object LastWriteTime -Descending | Select-Object -First 1
    $copy = Join-Path $env:TEMP ("cryptpacket-smoke-" + ($project -replace "^:fabric:mc-", "") + ".jar")
    Copy-Item $jar.FullName $copy -Force
    $copy
}

function Invoke-Client([string]$version, [string]$name, [string[]]$gradleArgs, [string]$successPattern) {
    $ErrorActionPreference = "Continue"
    Stop-Client
    $log = Join-Path $work "$name.log"
    $command = "gradle " + ($gradleArgs -join " ") + " > `"$log`" 2>&1"
    $process = Start-Process -FilePath "cmd.exe" -ArgumentList "/c", $command -WindowStyle Hidden -PassThru
    $deadline = (Get-Date).AddSeconds($TimeoutSeconds)
    while (-not $process.HasExited -and (Get-Date) -lt $deadline) {
        # A mod-less client never exits by itself: stop it as soon as the backend reports the player.
        if ($successPattern -and (Get-Logs "minecraft") -match $successPattern) { break }
        Start-Sleep -Seconds 3
    }
    $timedOut = -not $process.HasExited -and -not ($successPattern -and (Get-Logs "minecraft") -match $successPattern)
    Stop-Client
    & taskkill /T /F /PID $process.Id 2>&1 | Out-Null
    [pscustomobject]@{ Out = (Get-Content $log -Raw -ErrorAction SilentlyContinue); TimedOut = $timedOut }
}

Push-Location $root
try {
    Remove-Item $work -Recurse -Force -ErrorAction SilentlyContinue
    New-Item -ItemType Directory -Force $work | Out-Null
    gradle :velocity:jar --console=plain -q
    if ($LASTEXITCODE -ne 0) { throw "build failed: velocity" }
    $jars = @{}
    if ($Mode -eq "mod") {
        foreach ($project in ($Versions | ForEach-Object { Get-Project $_ } | Select-Object -Unique)) {
            $jars[$project] = Build-HarnessJar $project
        }
    }

    Write-Utf8 (Join-Path $pluginDir "config.toml") "require-encryption = false`n"
    Remove-Item (Join-Path $pluginDir "keys") -Recurse -Force -ErrorAction SilentlyContinue
    & { $ErrorActionPreference = "Continue"; docker compose -f $compose up -d session 2>&1 | Out-Null
        docker compose -f $compose up -d --force-recreate velocity 2>&1 | Out-Null }
    Wait-Log "velocity" "Done \("

    foreach ($version in $Versions) {
        Write-Host "== $version ($Mode)"
        $project = Get-Project $version
        $name = $version
        try {
            & { $ErrorActionPreference = "Continue"
                docker compose -f $compose --profile backend rm -fsv minecraft 2>&1 | Out-Null
                $env:MC_VERSION = $version
                docker compose -f $compose --profile backend up -d minecraft 2>&1 | Out-Null }
            Wait-Log "minecraft" "Done \("
            $base = @("${project}:runProductionClient", "--console=plain", "`"-Dcryptpacket.autoconnect=localhost:25565`"",
                "`"-Pmc=$version`"")
            if ($Mode -eq "mod") {
                $cfg = Join-Path $work "cfg-$version"
                $r = Invoke-Client $version $name ($base + @("`"-Dcryptpacket.configDir=$cfg`"", "`"-PprodJar=$($jars[$project])`"")) $null
                $ok = $r.Out -match "record_layer=true" -and $r.Out -match "play_joined"
            }
            else {
                # A fresh game directory opens the accessibility onboarding screen, which blocks the automatic join.
                $options = Join-Path $root ("fabric\" + ($project -replace "^:fabric:", "") + "\run-prod-$version\options.txt")
                New-Item -ItemType Directory -Force (Split-Path $options -Parent) | Out-Null
                $lines = @(if (Test-Path $options) { Get-Content $options | Where-Object { $_ -notmatch "^onboardAccessibility:" } })
                [IO.File]::WriteAllLines($options, ($lines + "onboardAccessibility:false"), (New-Object Text.UTF8Encoding($false)))
                $r = Invoke-Client $version $name ($base + @("-PnoMods=true", "`"-PquickPlay=localhost:25565`"")) "joined the game"
                $ok = (Get-Logs "minecraft") -match "joined the game"
            }
            $results[$version] = if ($ok) { "PASS" } elseif ($r.TimedOut) { "FAIL (timed out)" } else { "FAIL" }
        }
        catch {
            $results[$version] = "FAIL ($($_.Exception.Message))"
        }
        Write-Host "   $($results[$version])"
    }
}
finally {
    Stop-Client
    & { $ErrorActionPreference = "Continue"; docker compose -f $compose --profile backend down -v 2>&1 | Out-Null }
    Pop-Location
}

Write-Host ""
$results.GetEnumerator() | ForEach-Object { Write-Host ("{0,-10} {1}" -f $_.Key, $_.Value) }
if ($results.Values | Where-Object { $_ -ne "PASS" }) { exit 1 }
Write-Host "all versions passed"
