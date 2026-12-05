# CryptPacket

Authenticated encryption between Minecraft Java clients and a server or proxy.

CryptPacket exchanges keys at login, by default with a post-quantum X25519+ML-KEM-768 hybrid, then encrypts and authenticates every packet.
It is meant to be stronger than Java Edition's own encryption, which relies on RSA-1024 and cannot detect tampering.

Players without the mod can still join, unless the server turns on `require-encryption`.

## What you need

| Where | File | Loader |
| --- | --- | --- |
| Player's game | `cryptpacket-fabric-<version>+1.21.jar` (Minecraft 1.21 - 1.21.11, Java 21+) | Fabric |
| Player's game | `cryptpacket-fabric-<version>+26.jar` (Minecraft 26.1 - 26.3, Java 25+) | Fabric |
| Paper, Spigot, Bukkit, Folia | `cryptpacket-bukkit-<version>.jar` | Paper / Spigot / Folia |
| Velocity proxy | `cryptpacket-velocity-<version>.jar` | Velocity |
| BungeeCord proxy | `cryptpacket-bungee-<version>.jar` | BungeeCord |

The mod needs Fabric Loader 0.20.1 or newer and Fabric API. Server plugins need Java 21 or newer. Install the plugin on the server or proxy that players connect to. Do not put it on a backend that only a proxy connects to.

## For players

1. Put the jar that matches your Minecraft version in `mods/`.
2. Join a server that runs CryptPacket. Its key fingerprint is pinned the first time, and the F3 screen shows `CryptPacket: encrypted (<suite>)`.
3. If the server later presents a different key, the connection is refused. The disconnect screen offers "Trust the new key..." behind a confirmation. Accept only a fingerprint the server operator announced. If a pinned server stops encrypting, the connection is refused too; "Join without encryption..." on that screen lets you in behind a warning, and after that you are not asked again until the server encrypts again.
4. Optionally, open the settings with the "CryptPacket" button on the server list (or from Mod Menu, if you have it): turn encryption off, or choose which key exchanges to accept (X25519+ML-KEM-768, which servers use as standard, X25519, X25519+ML-KEM-1024). The server decides the cipher used and the priority order. A server that offers only suites you turned off is refused.

Pins are stored in `config/cryptpacket/trust.json`.

## For server owners

1. Put the plugin jar in `plugins` and start the server.
2. The log shows the key fingerprint. `/cryptpacket info` (permission `cryptpacket.admin`) prints it again. Publish it so players can compare.
3. Optionally edit the config and restart:

```yaml
# Suites offered to clients, in order of preference.
suites:
  - noise-nxhfs-25519+mlkem768-chachapoly-sha256  # post-quantum hybrid
  - noise-nx-25519-chachapoly-sha256

# Disconnect clients that do not support CryptPacket.
require-encryption: false
```

(Velocity uses `plugins/cryptpacket/config.toml` with the same two keys.)

The PROXY protocol (HAProxy and other load balancers) can be enabled on Velocity, Paper and BungeeCord.

Keep the files in `keys/` private. Replacing the key makes every client that pinned the old one ask its player to approve the new fingerprint.

## How it works

- The handshake is [Noise NX](https://noiseprotocol.org/) with X25519 and SHA-256. Records are sealed with ChaCha20-Poly1305 or AES-256-GCM.
- With the hybrid, traffic recorded today stays secret as long as either X25519 or ML-KEM holds.
- It runs in the login phase, with login plugin messages (`cryptpacket:hello`, `cryptpacket:handshake`). The server software itself never sees it; once it is done, every packet is sealed in a record.
- The client pins the server key on first use, like SSH. After that, a man in the middle cannot swap the key unnoticed. The first connection is only as safe as your check of the fingerprint. A server has one key for all suites, so adding a suite does not ask players to approve anything.
- A client or server that does not know CryptPacket answers "not understood" and the connection continues as normal.
- A pinned server that stops encrypting is refused by the client, so downgrading is not silent. Only the player can allow it, and the choice ends when the server encrypts again.
- Paper, Spigot and BungeeCord have no login-phase API, so the plugin installs a small Netty handler in front of each connection. If hooking fails, logins continue unencrypted, or are refused when `require-encryption` is on.

## Limits

- Closing a connection is not authenticated. Someone on the path can end a connection early, as they always could with a TCP reset. They cannot alter, reorder or inject data.
- Each packet is its own record (2 bytes length + 16 bytes tag), which costs a little bandwidth and CPU.
- The post-quantum part covers secrecy only. The server still proves its identity with X25519, which a large quantum computer could forge.
- The hybrid handshake follows a Noise extension that is not final (KEM-based hybrid forward secrecy, revision 1) and publishes no test vectors.
- Encryption protects data in transit. It does not replace Mojang authentication or a firewall.

---

The rest of this file is reference material: [Building](#building-from-source) · [Server configuration](#server-configuration) · [Velocity](#velocity) · [Paper, Spigot, Bukkit, Folia](#paper-spigot-bukkit-folia) · [BungeeCord](#bungeecord) · [Fabric client](#fabric-client) · [Performance](#performance) · [Tested versions](#tested-versions) · [Testing](#testing) · [License](#license)

## Building from source

| Jar | Command | Output |
| --- | --- | --- |
| Velocity | `gradle :velocity:build` | `velocity/build/libs/` |
| Bukkit family | `gradle :bukkit:jar` | `bukkit/build/libs/` |
| BungeeCord | `gradle :bungee:jar` | `bungee/build/libs/` |
| Fabric 26.x | `gradle :fabric:mc-26:build` | `fabric/mc-26/build/libs/` |
| Fabric 1.21.x | `gradle :fabric:mc-1.21:remapJar` (or `build`) | `fabric/mc-1.21/build/libs/` |

The jar in `fabric/mc-1.21/build/devlibs/` is a development jar and must not be distributed.

## Server configuration

| Server side | Config | Keys |
| --- | --- | --- |
| Velocity | `plugins/cryptpacket/config.toml` | `plugins/cryptpacket/keys/` |
| Paper, Spigot, Bukkit, Folia | `plugins/CryptPacket/config.yml` | `plugins/CryptPacket/keys/` |
| BungeeCord | `plugins/CryptPacket/config.yml` | `plugins/CryptPacket/keys/` |

The config file is created with its defaults on first start. Restart after editing it.

**Suites**, all based on Noise NX with X25519 and SHA-256:

| Suite id | Key exchange | Cipher |
| --- | --- | --- |
| `noise-nxhfs-25519+mlkem768-chachapoly-sha256` | X25519 + ML-KEM-768 | ChaCha20-Poly1305 |
| `noise-nxhfs-25519+mlkem768-aesgcm-sha256` | X25519 + ML-KEM-768 | AES-256-GCM |
| `noise-nx-25519-chachapoly-sha256` | X25519 | ChaCha20-Poly1305 |
| `noise-nx-25519-aesgcm-sha256` | X25519 | AES-256-GCM |
| `noise-nxhfs-25519+mlkem1024-chachapoly-sha256` | X25519 + ML-KEM-1024 | ChaCha20-Poly1305 |
| `noise-nxhfs-25519+mlkem1024-aesgcm-sha256` | X25519 + ML-KEM-1024 | AES-256-GCM |

A new config offers the ML-KEM-768 ChaCha20-Poly1305 suite first and the classical one second; the ML-KEM-1024 suites are offered only when you list them. Clients accept all six and take the first one the server offers. A config file that already exists is not changed. The hybrid suites are Noise `NXhfs`: the extension's `e1` and `ekem1` tokens carry an ML-KEM public key and ciphertext, which adds about 1.2 KB (ML-KEM-768) or 1.6 KB (ML-KEM-1024) to each direction of every login. Packets after the login are the same size with every suite. ML-KEM comes from Bouncy Castle (bundled), because Java 21 has none.

All suites use the same server key (`keys/x25519.key`) and so the same fingerprint. A client that pinned it accepts another suite without asking.

**`require-encryption`**: when `true`, clients without CryptPacket support are disconnected and told why ("This server requires CryptPacket encryption...").

**Keys**: keep them private. If a key is replaced, clients that pinned the old one refuse to connect until they approve the new fingerprint. New key files are readable only by their owner (mode `rw-------`; on Windows the ACL is reduced to the creating user). Files created by an earlier build keep their old permissions, so tighten them yourself.

## Velocity

```toml
# Suites offered to clients, in order of preference.
suites = ["noise-nxhfs-25519+mlkem768-chachapoly-sha256", "noise-nx-25519-chachapoly-sha256"]

# Disconnect clients that do not support CryptPacket.
require-encryption = false
```

`/cryptpacket info` prints the fingerprints together with the current `require-encryption` value.

The plugin is compiled against Velocity API 3.5.1 with `--release 21`, and has been tested on Velocity 3.4.0 and 4.3.1. It needs a Java 21 or newer runtime.

## Paper, Spigot, Bukkit, Folia

`cryptpacket.admin` is granted to operators by default.

Neither Bukkit nor Paper offers a hook into the login phase, so the plugin installs its own Netty handler at the head of every connection the server accepts. The handler holds back the handshake and login start packets, runs the negotiation with login plugin messages (Minecraft 1.13 and newer), and then hands the held packets to the server unchanged; the server never sees the negotiation. Status pings are passed through untouched. This reaches into the server's internals: the list of listening channels is found by its type, and a server version where that fails logs an error. If that happens, logins continue unencrypted, or are refused when `require-encryption` is `true`.

The jar needs Java 21 or newer. It is built against the Spigot 1.21 API and declares `api-version: 1.13`.

**Behind a proxy**: do not install the plugin on a backend server that only the proxy connects to, and never set `require-encryption: true` there. The proxy cannot negotiate encryption with a backend (it answers the query with "not understood"), so every player would be refused. Install it on the proxy, or on a server players connect to directly.

## BungeeCord

`/cryptpacket` prints the fingerprints again (permission `cryptpacket.admin`).

The plugin uses the BungeeCord API `ProxyServer.Unsafe#setFrontendChannelInitializer` to put the same login handler in front of every client connection, so it needs a BungeeCord build that has this API (compiled against `1.21-R0.4`). On a build without it, the plugin logs an error and logins continue unencrypted, or are refused when `require-encryption` is `true`. Java 21 or newer is required.

## Fabric client

Client-side only. Pick the jar that matches the client's Minecraft version (see [What you need](#what-you-need)).

**Pinning**: compare the fingerprint pinned on the first connection with the one the server operator published. Pins are keyed by the address typed in the server list (`host:port`, lower case, default port 25565), so the same server under another name is a separate pin. A connection without a server-list entry uses the host name it was opened with. Several clients may share one config directory: every change re-reads `trust.json` under a lock (`trust.json.lock`), so pins made by another client are kept.

**Changed key**: the "Trust the new key..." button stays available for 10 minutes after the refusal. After you accept, the same button reconnects with the server-list entry that was refused (it is disabled when the connection had no entry; use the server list then). The same button appears when a pinned server uses a suite you have no pin for and presents a different key; the dialog then shows no pinned key for that suite. Approving a key drops the server's other pins, so the replaced key is not accepted under any suite.

**Server stopped encrypting**: a pinned server that does not encrypt is refused, and the disconnect screen offers "Join without encryption...". After a warning it reconnects with the same server-list entry. Once that join succeeds, the choice is saved in `trust.json` (the `plaintext` list) and the server is joined without asking, so a server that removed CryptPacket does not keep prompting. The pin is kept: when the server offers CryptPacket again the choice is dropped, the same key is accepted as before and a different one needs approval. A stripped layer looks the same as a server that removed CryptPacket, and an attacker who stays on the path is not reported again, so use the button only when you believe the server really stopped using it. To be asked again before then, remove the address from the `plaintext` list. The button is not shown when the trust data is unreadable or the connection had no server-list entry.

**Settings**: the "CryptPacket" button in the top right corner of the server list opens them, and so does the mod's entry in [Mod Menu](https://modrinth.com/mod/modmenu) when that is installed (it is not required). There are two kinds of switches, saved to `config/cryptpacket.json` when you leave the screen and used from the next connection:

- **Encryption**: off makes the client behave as if the mod were not installed. Servers that require encryption refuse it, and pinned servers are no longer refused when they do not encrypt. Turning it off asks for a confirmation. Pins are kept.
- **Key exchange**: X25519+ML-KEM-768 and X25519, each switching both of its ciphers (ChaCha20-Poly1305 and AES-256-GCM); at least one stays on. To accept only one cipher, edit the file; the screen then shows `partly`. The order is the server's: the client takes the first offered suite that it accepts. If a server offers suites this version knows but all of them are off, the connection is refused with their names. If it offers only suites unknown to this version, an unpinned server is joined without CryptPacket encryption (the log says `event=unencrypted_fallback`) and a pinned one is refused.

**Unreadable files**: if `trust.json` or `cryptpacket.json` cannot be read, connections are refused until the file is fixed. The files are never overwritten or treated as empty. Connections to this machine (singleplayer and loopback addresses such as `localhost`) are still allowed, without encryption; LAN addresses are refused like any other server.

**Debug screen**: F3 shows `CryptPacket: encrypted (<suite>)`, `CryptPacket: not encrypted` or, when it was turned off in the settings, `CryptPacket: off` in the left column, below the version line. Singleplayer worlds show nothing. The line is added by a mixin that is not required: if a Minecraft release changes that part of the debug screen, only the line is lost.

**Options file**: `config/cryptpacket.json` is optional; the settings screen writes it, or you can by hand while the game is closed (these are the defaults):

```json
{"enabled": true, "trustOnFirstUse": true, "suites": ["noise-nxhfs-25519+mlkem768-chachapoly-sha256", "noise-nxhfs-25519+mlkem768-aesgcm-sha256", "noise-nx-25519-chachapoly-sha256", "noise-nx-25519-aesgcm-sha256"]}
```

With `trustOnFirstUse` set to `false`, unknown servers are not pinned automatically; add the fingerprint to `trust.json` yourself before connecting (one suite is enough, the same key is then accepted for the others):

```json
{"version": 1, "servers": {"play.example.com:25565": {"noise-nx-25519-chachapoly-sha256": "SHA256:..."}}}
```

## Performance

On one core with Java 21, sealing and opening 1 KiB records runs at about 300 MB/s (about 3.4 µs per record), and small records at about 1 µs.

## Tested versions

### Fabric client

All of these ran on a real client against the Docker stack with a fake session server.

Run with the current suites:

- Full check (the 24 checks of `integration/verify-fabric.ps1`): the `+1.21` jar on Minecraft 1.21.8 in a production-like runtime, that is the official obfuscated client with intermediary mappings and the mod loaded as a jar with its dependencies nested (jar-in-jar). It includes that the ML-KEM-768 suite is negotiated by default, that a server which chose ML-KEM-1024 is accepted, and that a client which pinned a server's classical suite accepts the hybrid one without asking. It also covers turning CryptPacket off in the settings, a server that offers only suites turned off there, and "Join without encryption..." on both refusal paths (before and after the Mojang join): declining the warning, joining, joining again without being asked, and protection returning once the server encrypts again. Its screens were checked by screenshot in Japanese.
- Settings screen with its three key exchanges, production-like runtime: 1.21.8 (Japanese) and 26.3 (English).

Run with builds from before the ML-KEM-1024 suites, and not repeated since:

- Full check (23 checks, all of the above but the ML-KEM-1024 one) of the `+26` code on 26.3, on a development client. Its screens were checked by screenshot in English.
- Short check (`integration/smoke-fabric.ps1`: the client starts, negotiates the hybrid suite and joins the world through the proxy), production-like runtime: the `+26` jar on 26.1 and 26.3.
- Settings screen (then with two key exchanges), production-like runtime: on every release from 1.21 through 1.21.11 and on 26.1, 26.1.1, 26.1.2, 26.2 and 26.3, the development harness opened it from the server list button, switched a key exchange and the encryption off (through the confirmation), saved and returned, and took screenshots. No widgets overlapped. Opening it through Mod Menu was checked on 1.21, 1.21.11, 26.1 and 26.3, and the Japanese texts on 1.21. The harness runs the buttons' actions; no real mouse clicks or window resizing were involved.

Run with builds from before the hybrid suites, and not repeated since:

- Full check (13 checks at the time) of the `+1.21` jar on 1.21.4 (Velocity 3.4.0) and 1.21.11 (Velocity 4.3.1), production-like runtime, and of the `+26` jar on 26.1, on a development client. The 26.3 production-like client crashed at startup on the test machine in about half of the launches, with and without CryptPacket (native access violations), so the full check could not be run to completion in that mode; every scenario that did start passed.
- Short check of the `+1.21` jar on every release from 1.21 through 1.21.10 (1.21, 1.21.1 to 1.21.7, 1.21.9 and 1.21.10), which together with the full checks covers 1.21 through 1.21.11, and of the `+26` jar on 26.1.1, 26.1.2 and 26.2 (one jar compiled against 26.1).
- A client without any mod (Fabric Loader only) joins a proxy that has the plugin installed: checked on 1.21.8 (`smoke-fabric.ps1 -Mode vanilla`).
- Approving a changed key and the automatic reconnect were clicked through by hand on 26.3 and 1.21.11, and cancelling the countdown by leaving the screen on 26.3.

### Server plugins

Run on Minecraft 1.21.8 with the current suites:

- `integration/verify-server.ps1` (14 checks with a protocol 772 headless client, `require-encryption` off and on): Paper and Folia with the Bukkit plugin, and BungeeCord with the BungeeCord plugin, forwarding to a vanilla server. The ML-KEM-768 suite was negotiated.
- PROXY protocol v1 and v2 enabled, the headless client behind a forwarder that adds the header, `require-encryption` off and on, with an ML-KEM-1024 suite: Paper, BungeeCord, and Velocity (with `tcp-fast-open` on as well; the test client did not use Fast Open itself).

Run with a build from before the ML-KEM-1024 suites and the PROXY protocol fix, and not repeated since:

- BungeeCord in online mode (`verify-server.ps1 -Target bungee -Online`, 15 checks): BungeeCord authenticated the players against a fake session server that answers to `sessionserver.mojang.com` inside the Docker network, with CryptPacket negotiated first and Mojang's encryption on top.
- Velocity in front of Paper with the plugin on both (`smoke-server.ps1 -Proxy velocity`): a real client with the mod and one without it joined.

Run with a build from before the hybrid suites, and not repeated since:

- `verify-server.ps1` on Spigot 1.21.8 and Purpur 1.21.8.
- On a real client (1.21.8, offline mode), the `+1.21` jar joined Paper directly and through BungeeCord with `record_layer=true`, and a client without any mod joined Paper. Paper in online mode (fake session server) negotiated CryptPacket first and Mojang's own encryption on top of it. BungeeCord in front of a Paper backend, both with the plugin and `require-encryption: false`, let both an encrypted and a vanilla client in.
- Folia 1.21.8 with a real client (`integration/smoke-server.ps1 -ServerType FOLIA`): the `+1.21` jar encrypted and joined, a client without any mod joined, `/cryptpacket info` answered, and the plugin disabled at shutdown; the server log had no plugin warnings, errors or stack traces. (Folia logs `No key layers in MapLike[{}]` while it creates the flat test world, with or without the plugin.)
- With `require-encryption: true` on a backend behind Velocity nobody gets in, as the [warning above](#paper-spigot-bukkit-folia) says: the backend logs `rejected: client does not support encryption` for the proxy's connection.
- The failure path (`verify-server.ps1 -HookFailure`, started with `-Dcryptpacket.simulateHookFailure=true`, which makes the hook fail on purpose): with `require-encryption: false` logins continue unencrypted, with `true` every login is refused with a message, on Paper and on BungeeCord. The server list ping keeps working.
- Reloading (`verify-server.ps1 -Target paper -Reload`, Paper's `/bukkit:reload confirm`): the plugin was disabled and enabled again, and encrypted, vanilla and injected connections behaved as before.

### Not verified

- Server plugins on Minecraft versions other than 1.21.8 (the login messages exist since 1.13, but nothing older than 1.21 was run).
- Bukkit forks other than Paper, Spigot, Folia and Purpur, and BungeeCord forks.
- Real Mojang authentication (the tests used a fake session server).
- Launchers such as the official launcher or Prism.
- Coexistence with other mods.

## Testing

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

## License

Copyright (C) 2026 siiart. GPL-3.0-only; see `LICENSE`. Every jar bundles parts of Bouncy Castle (MIT), and the Velocity jar also NightConfig (LGPL-3.0); see `THIRD-PARTY-NOTICES.md`.
