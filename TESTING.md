# Testing CryptPacket

How to run the tests, and what they have been run on. For what CryptPacket is and how to use it, see the [README](README.md).

## Tested environments

The end-to-end runs use Docker with a fake session server. "Earlier builds only" means that the environment has not been run again since the code changed.

| | Run with the latest code | Run with earlier builds only |
| --- | --- | --- |
| Fabric client | 26.3 and 1.21.8 (development client, part of the checks); 1.21.11 (release jar in a client with many other mods, started from a third-party launcher such as Modrinth App or Prism, with a real Mojang login, against Velocity) | the other releases from 1.21 to 1.21.11 and from 26.1 to 26.2; release jars in a production-like runtime |
| Server plugins | Paper 1.17.1, 1.18.2, 1.19, 1.19.2, 1.19.4, 1.20.4 (the Bukkit plugin on Java 17, `PAPER_IMAGE=java17`), 1.21.8 and 26.3, BungeeCord (also in online mode), Waterfall 1.21 build 615 (with PROXY protocol on), Velocity 4.3.1, the Fabric mod on a Fabric server (1.21.8, 26.3) | Folia, Spigot and Purpur 1.21.8; Velocity 3.4.0 |
| NeoForge mod (client and server) | 26.1 (26.1.0 and 26.1.2), 26.2, 26.3 and 21.8: development client and server, with the approval screens and the server list marks (the settings screen on 26.3 and 21.8 only); 21.11: development client and server; 21.8 also with the jar on a production server and in a client's `mods`, and 21.11 with the jar in a client's `mods` | |
| Connection options | | PROXY protocol v1 and v2; TCP Fast Open on Velocity |

### Not verified

- The official Minecraft launcher.
- Coexistence with other mods: only one everyday Fabric 1.21.11 client with many mods (including ViaFabricPlus) was tried, against a Velocity server. It joined and encrypted, and the server list tooltip and the settings button were adjusted to share the screen with the other mods' ones. Other mod combinations, NeoForge and 26.x were not tried.
- NeoForge: only 21.8, 21.11 and the 26.x releases 26.1.0, 26.1.2, 26.2 and 26.3 were run. The other releases from 21.0 to 21.10 and 26.1.1 were only compiled against. The settings screen was run on 21.8 and 26.3 only; the approval screens and the server list marks on 21.8 and 26.1 to 26.3; the Mods screen on 26.1.0, 26.1.2 and 26.3; the F3 line on 21.11 and 26.3 only. The `+26` jar itself was not run in a production runtime (only the development client and server).
- The Bukkit plugin on versions between the tested ones (for example 1.19.3, 1.20.1, 1.20.6, 1.21.1), and on Java 17 with Spigot, Folia or Purpur. Velocity and BungeeCord with players older than 1.21.8 (the login messages exist since 1.13).
- Bukkit forks other than Paper, Spigot, Folia and Purpur, and BungeeCord forks other than Waterfall.
- IPv6 over a network; only the loopback address was used.

## Running the tests

- `gradle build` runs the unit tests of every module. For the core module it also repeats them against the jar with the relocated Bouncy Castle (`:core:shadedTest`), and checks ML-KEM-768 and ML-KEM-1024 in both directions against the JDK's own implementation on Java 25 (`:core:testJdk25`).
- `integration/verify-velocity.ps1` runs the Velocity plugin against real proxies and backends in Docker (requires Docker Desktop).
- `integration/verify-server.ps1 -Target paper|bungee|fabric` runs the Bukkit plugin, the BungeeCord plugin or the Fabric mod (`-McVersion 1.21.8 -Protocol 772`, or `26.3` with `777`; the Fabric API jar is taken from the Gradle cache of an earlier client build) against a real server in Docker with the headless test client (upgrade, the hybrid suite, vanilla fallback, refused plaintext injection, clients older than 1.13, server list ping, with `require-encryption` off and on). `-ServerType` picks another Bukkit server (`SPIGOT`, `FOLIA`, `PURPUR`, ...), `-McVersion` and `-Protocol` the version. The servers run in offline mode unless `-Online` (BungeeCord) is given, which adds a check that the player was authenticated. Instead of those checks, `-HookFailure` makes the hook fail on purpose (`-Dcryptpacket.simulateHookFailure=true`) and checks that logins continue unencrypted with `require-encryption` off and are refused with it on; `-BrokenConfig` starts with configurations the plugin cannot load and checks that logins are refused unless the file plainly says that encryption is optional; `-Reload` (Paper) reloads the server and checks that the plugin disables and enables again; `-FailClosed` (Fabric) checks that the server stops when the config or the hook fails and encryption is, or may be, required. `-Identity` (`ml-dsa-65`, `ed25519` or `ml-dsa-65+ed25519`) sets the identity algorithms of the server.
- `integration/smoke-server.ps1` is the same with a real Fabric client (1.21.x) against a Bukkit-family server (`-ServerType`), optionally behind Velocity (`-Proxy velocity`, with `-ProxyRequires`, `-BackendRequires` and `-ExpectRefused`). It checks the server log for plugin errors and the plugin's shutdown.
- `integration/verify-fabric.ps1` launches a real Minecraft client against the same Docker stack (requires Docker Desktop; takes several minutes). Parameters:
  - `-Project`: Gradle project of the client (default `:fabric:mc-26`; use `:fabric:mc-1.21` for the 1.21.x jar).
  - `-McVersion`: Minecraft version of the client and the backend server (default: 26.3, or 1.21.8 with `:fabric:mc-1.21`).
  - `-Task`: Gradle task that launches the client (default `runClient`; `runProductionClient` runs a prebuilt jar in a production-like runtime).
  - `-GradleArgs`: extra Gradle arguments.
- The settings screen is walked through by the same development harness: build a jar with `-PwithHarness=true`, then run `runProductionClient` with `-Dcryptpacket.uiTest=true -Dcryptpacket.configDir=<dir> -PprodJar=<jar>` (add `-PwithModMenu=true` to include Mod Menu). Screenshots go to the run directory's `screenshots`.
- The server list marks are checked the same way, in two launches with one config directory: first join `localhost:25565` (`-Dcryptpacket.autoconnect=localhost:25565`), which saves the key, then start with `-Dcryptpacket.pingTest=true`. It lists the proxy twice (once by an address that was never joined), plus a server without the plugin, and screenshots the bars and their tooltips. The 1.21.x jar needs `runProductionClient`, because one of its hooks is named as the game has it at run time. `verify-server.ps1` checks the mark in the ping answer of Paper and BungeeCord, and that `show-in-server-list: false` removes it.
- The NeoForge mod has no script yet. `gradle :neoforge:mc-1.21:runServer` and `runClient` (`:neoforge:mc-26:` for 26.x; `-Pnf=<NeoForge version>` picks the version to run, `-Dcryptpacket.configDir=<dir>` the config directory, `-PquickPlay=<host:port>` the server to join) start the development server and client; the jar itself is checked by putting it in the `mods` folder of a NeoForge server and of a NeoForge client. The development client also runs the harness that walks through the settings screen (`-Dcryptpacket.uiTest=true`) and the approval screens (`-Dcryptpacket.approvalTest=true -Dcryptpacket.autoconnect=<host:port> -Dcryptpacket.pin=<host:port>`, against a development server with `white-list=false`); the server list marks with `-Dcryptpacket.pingTest=true`, after one launch with `-Dcryptpacket.autoconnect=<host:port>` and the same config directory that joins and saves the key (`-Dcryptpacket.pingServer=<host:port>` names the server when the launch has no `autoconnect`, as on Fabric, and `-Dcryptpacket.pingPlain=<host:port>` is the entry for a server without the plugin). `-Dcryptpacket.modList=true` opens NeoForge's Mods screen with CryptPacket selected and takes a screenshot of it, to look at the icon, and `-Dcryptpacket.debugScreen=true` (with `autoconnect`) turns the F3 screen on after the join and takes a screenshot, to look for the encryption line. Screenshots go to the run directory's `screenshots`.
- `integration/smoke-fabric.ps1` is the short version: one client launch per Minecraft version (`-Versions`), either with the harness jar (`-Mode mod`: encrypts and joins) or with no mod at all (`-Mode vanilla`: joins the world). It builds the harness jars itself.
- Both scripts and `verify-velocity.ps1` run against Velocity 4.x by default. For Velocity 3.x set `PROXY_DIR=proxy-v3` and `VELOCITY_VERSION=3.4.0-SNAPSHOT` in the environment (a proxy directory next to `integration/docker/proxy`, with its `lobby` server set to `minecraft:25565`).

Example: verify the 1.21.x jar on Minecraft 1.21.8. First build a verification jar that includes the development harness and copy it, because later builds overwrite it:

```powershell
gradle :fabric:mc-1.21:remapJar -PwithHarness=true
Copy-Item fabric/mc-1.21/build/libs/cryptpacket-fabric-1.0.1+1.21.jar $env:TEMP/cryptpacket-verify.jar
powershell -File integration/verify-fabric.ps1 -Project :fabric:mc-1.21 -McVersion 1.21.8 -Task runProductionClient -GradleArgs "-PprodJar=$env:TEMP/cryptpacket-verify.jar"
```

`-PprodJar` needs an absolute path to the jar. The harness jar is for verification only and must never be distributed.

In Windows PowerShell 5.1, a bare `-Pmc=1.21.11` typed by hand is split at the dots; pass such properties through the script (`-McVersion`) or quote them.
