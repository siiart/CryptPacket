# Testing CryptPacket

What was verified, and how to run the tests. For what CryptPacket is and how to use it, see the [README](README.md).

## Tested versions

### Fabric client

All of these ran on a real client against the Docker stack with a fake session server.

Run with the current suites:

- Full check (the 25 checks of `integration/verify-fabric.ps1`): the `+1.21` jar on Minecraft 1.21.8 in a production-like runtime, that is the official obfuscated client with intermediary mappings and the mod loaded as a jar with its dependencies nested (jar-in-jar). It includes that the ML-KEM-768 suite is negotiated by default, that a client which accepts only ML-KEM-1024 gets it from a server with the default config, that a server which chose ML-KEM-1024 alone is accepted, and that a client which pinned a server's classical suite accepts the hybrid one without asking. It also covers turning CryptPacket off in the settings, a server that offers only suites turned off there, and "Join without encryption..." on both refusal paths (before and after the Mojang join): declining the warning, joining, joining again without being asked, and protection returning once the server encrypts again. Its screens were checked by screenshot in Japanese.
- Settings screen with its three key exchanges, production-like runtime: 1.21.8 (Japanese) and 26.3 (English).

Run with builds from before the ML-KEM-1024 suites, and not repeated since:

- Full check (23 checks, all of the above but the two ML-KEM-1024 ones) of the `+26` code on 26.3, on a development client. Its screens were checked by screenshot in English.
- Short check (`integration/smoke-fabric.ps1`: the client starts, negotiates the hybrid suite and joins the world through the proxy), production-like runtime: the `+26` jar on 26.1 and 26.3.
- Settings screen (then with two key exchanges), production-like runtime: on every release from 1.21 through 1.21.11 and on 26.1, 26.1.1, 26.1.2, 26.2 and 26.3, the development harness opened it from the server list button, switched a key exchange and the encryption off (through the confirmation), saved and returned, and took screenshots. No widgets overlapped. Opening it through Mod Menu was checked on 1.21, 1.21.11, 26.1 and 26.3, and the Japanese texts on 1.21. The harness runs the buttons' actions; no real mouse clicks or window resizing were involved.

Run with builds from before the hybrid suites, and not repeated since:

- Full check (13 checks at the time) of the `+1.21` jar on 1.21.4 (Velocity 3.4.0) and 1.21.11 (Velocity 4.3.1), production-like runtime, and of the `+26` jar on 26.1, on a development client. The 26.3 production-like client crashed at startup on the test machine in about half of the launches, with and without CryptPacket (native access violations), so the full check could not be run to completion in that mode; every scenario that did start passed.
- Short check of the `+1.21` jar on every release from 1.21 through 1.21.10 (1.21, 1.21.1 to 1.21.7, 1.21.9 and 1.21.10), which together with the full checks covers 1.21 through 1.21.11, and of the `+26` jar on 26.1.1, 26.1.2 and 26.2 (one jar compiled against 26.1).
- A client without any mod (Fabric Loader only) joins a proxy that has the plugin installed: checked on 1.21.8 (`smoke-fabric.ps1 -Mode vanilla`).
- Approving a changed key and the automatic reconnect were clicked through by hand on 26.3 and 1.21.11, and cancelling the countdown by leaving the screen on 26.3.

### Server plugins

The Velocity plugin has been tested on Velocity 3.4.0 and 4.3.1.

Run on Minecraft 1.21.8 with the current suites:

- `integration/verify-server.ps1` (14 checks with a protocol 772 headless client, `require-encryption` off and on): Paper and Folia with the Bukkit plugin, and BungeeCord with the BungeeCord plugin, forwarding to a vanilla server. The ML-KEM-768 suite was negotiated.
- PROXY protocol v1 and v2 enabled, the headless client behind a forwarder that adds the header, `require-encryption` off and on, with an ML-KEM-1024 suite: Paper, BungeeCord and Velocity. The Paper and BungeeCord logs named the sender given in the header.
- Velocity with `tcp-fast-open` on, `haproxy-protocol` off and on: the headless client went through a Linux relay that connects with TCP Fast Open, and the proxy's kernel counters showed data accepted in the SYN (the proxy needs `net.ipv4.tcp_fastopen=3` for that). Minecraft clients do not use Fast Open themselves.

Run with a build from before the ML-KEM-1024 suites and the PROXY protocol fix, and not repeated since:

- BungeeCord in online mode (`verify-server.ps1 -Target bungee -Online`, 15 checks): BungeeCord authenticated the players against a fake session server that answers to `sessionserver.mojang.com` inside the Docker network, with CryptPacket negotiated first and Mojang's encryption on top.
- Velocity in front of Paper with the plugin on both (`smoke-server.ps1 -Proxy velocity`): a real client with the mod and one without it joined.

Run with a build from before the hybrid suites, and not repeated since:

- `verify-server.ps1` on Spigot 1.21.8 and Purpur 1.21.8.
- On a real client (1.21.8, offline mode), the `+1.21` jar joined Paper directly and through BungeeCord with `record_layer=true`, and a client without any mod joined Paper. Paper in online mode (fake session server) negotiated CryptPacket first and Mojang's own encryption on top of it. BungeeCord in front of a Paper backend, both with the plugin and `require-encryption: false`, let both an encrypted and a vanilla client in.
- Folia 1.21.8 with a real client (`integration/smoke-server.ps1 -ServerType FOLIA`): the `+1.21` jar encrypted and joined, a client without any mod joined, `/cryptpacket info` answered, and the plugin disabled at shutdown; the server log had no plugin warnings, errors or stack traces. (Folia logs `No key layers in MapLike[{}]` while it creates the flat test world, with or without the plugin.)
- With `require-encryption: true` on a backend behind Velocity nobody gets in, as the [warning in the README](README.md#paper-spigot-bukkit-folia) says: the backend logs `rejected: client does not support encryption` for the proxy's connection.
- The failure path (`verify-server.ps1 -HookFailure`, started with `-Dcryptpacket.simulateHookFailure=true`, which makes the hook fail on purpose): with `require-encryption: false` logins continue unencrypted, with `true` every login is refused with a message, on Paper and on BungeeCord. The server list ping keeps working.
- Reloading (`verify-server.ps1 -Target paper -Reload`, Paper's `/bukkit:reload confirm`): the plugin was disabled and enabled again, and encrypted, vanilla and injected connections behaved as before.

### Not verified

- Server plugins on Minecraft versions other than 1.21.8 (the login messages exist since 1.13, but nothing older than 1.21 was run).
- Bukkit forks other than Paper, Spigot, Folia and Purpur, and BungeeCord forks.
- Real Mojang authentication (the tests used a fake session server).
- Launchers such as the official launcher or Prism.
- Coexistence with other mods.

## Running the tests

- `gradle build` runs the unit tests of every module. For the core module it also repeats them against the jar with the relocated Bouncy Castle (`:core:shadedTest`), and checks ML-KEM-768 and ML-KEM-1024 in both directions against the JDK's own implementation on Java 25 (`:core:testJdk25`).
- `integration/verify-velocity.ps1` runs the Velocity plugin against real proxies and backends in Docker (requires Docker Desktop).
- `integration/verify-server.ps1 -Target paper|bungee` runs the Bukkit or the BungeeCord plugin against a real server in Docker with the headless test client (14 checks: upgrade, the hybrid suite, vanilla fallback, refused plaintext injection, clients older than 1.13, server list ping, with `require-encryption` off and on). `-ServerType` picks another Bukkit server (`SPIGOT`, `FOLIA`, `PURPUR`, ...), `-McVersion` and `-Protocol` the version. The servers run in offline mode unless `-Online` (BungeeCord) is given. Instead of those checks, `-HookFailure`, `-Reload` (Paper) and `-Online` (BungeeCord) run the scenarios described above.
- `integration/smoke-server.ps1` is the same with a real Fabric client (1.21.x) against a Bukkit-family server (`-ServerType`), optionally behind Velocity (`-Proxy velocity`, with `-ProxyRequires`, `-BackendRequires` and `-ExpectRefused`). It checks the server log for plugin errors and the plugin's shutdown.
- `integration/verify-fabric.ps1` launches a real Minecraft client against the same Docker stack (requires Docker Desktop; takes several minutes). Parameters:
  - `-Project`: Gradle project of the client (default `:fabric:mc-26`; use `:fabric:mc-1.21` for the 1.21.x jar).
  - `-McVersion`: Minecraft version of the client and the backend server (default: 26.3; always set it for the 1.21.x jar).
  - `-Task`: Gradle task that launches the client (default `runClient`; `runProductionClient` runs a prebuilt jar in a production-like runtime).
  - `-GradleArgs`: extra Gradle arguments.
- The settings screen is walked through by the same development harness: build a jar with `-PwithHarness=true`, then run `runProductionClient` with `-Dcryptpacket.uiTest=true -Dcryptpacket.configDir=<dir> -PprodJar=<jar>` (add `-PwithModMenu=true` to include Mod Menu). Screenshots go to the run directory's `screenshots`.
- `integration/smoke-fabric.ps1` is the short version: one client launch per Minecraft version (`-Versions`), either with the harness jar (`-Mode mod`: encrypts and joins) or with no mod at all (`-Mode vanilla`: joins the world). It builds the harness jars itself.
- Both scripts and `verify-velocity.ps1` run against Velocity 4.x by default. For Velocity 3.x set `PROXY_DIR=proxy-v3` and `VELOCITY_VERSION=3.4.0-SNAPSHOT` in the environment (a proxy directory next to `integration/docker/proxy`, with its `lobby` server set to `minecraft:25565`).

Example: verify the 1.21.x jar on Minecraft 1.21.8. First build a verification jar that includes the development harness and copy it, because later builds overwrite it:

```powershell
gradle :fabric:mc-1.21:remapJar -PwithHarness=true
Copy-Item fabric/mc-1.21/build/libs/cryptpacket-fabric-0.1.0+1.21.jar $env:TEMP/cryptpacket-verify.jar
powershell -File integration/verify-fabric.ps1 -Project :fabric:mc-1.21 -McVersion 1.21.8 -Task runProductionClient -GradleArgs "-PprodJar=$env:TEMP/cryptpacket-verify.jar"
```

`-PprodJar` needs an absolute path to the jar. The harness jar is for verification only and must never be distributed.

In Windows PowerShell 5.1, a bare `-Pmc=1.21.11` typed by hand is split at the dots; pass such properties through the script (`-McVersion`) or quote them.
