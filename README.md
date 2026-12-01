# CryptPacket

Authenticated encryption between Minecraft Java clients and a Velocity proxy.
Vanilla clients keep working: they are connected without CryptPacket unless the server requires it.

The Fabric client mod supports Minecraft 1.21 through 1.21.11 and Minecraft 26.1 through 26.3 (see [Fabric client](#fabric-client)).
Clients without the mod connect unencrypted (or are refused when `require-encryption = true`).

## Velocity

1. Put `cryptpacket-velocity-0.1.0.jar` (built by `gradle :velocity:build` into `velocity/build/libs/`) in the proxy's `plugins` folder and start the proxy.
2. The proxy logs the key fingerprint of each offered suite. `/cryptpacket info` (permission `cryptpacket.admin`) prints it again, together with the current `require-encryption` value. Publish the fingerprint so players can verify it.
3. Edit `plugins/cryptpacket/config.toml` (created with these defaults on first start) and restart the proxy:

```toml
# Suites offered to clients, in order of preference.
suites = ["noise-nx-25519-chachapoly-sha256"]

# Disconnect clients that do not support CryptPacket.
require-encryption = false
```

Available suites: `noise-nx-25519-chachapoly-sha256` (ChaCha20-Poly1305, the default) and `noise-nx-25519-aesgcm-sha256` (AES-256-GCM). Both use Noise NX with X25519 and SHA-256, so they differ only in the cipher. Clients accept both by default. Each suite has its own server key and fingerprint, and clients pin them per suite. When you change `suites`, clients that pinned only the old suite are asked to trust the new one (see [Fabric client](#fabric-client)).

`require-encryption = true` disconnects clients without CryptPacket support and tells them why ("This server requires CryptPacket encryption...").

The identity key is stored in `plugins/cryptpacket/keys/`. Keep it private; if it is replaced, clients that pinned the old key will refuse to connect until they approve the new fingerprint.
New key files are readable only by their owner (mode `rw-------`; on Windows the ACL is reduced to the creating user). Files created by an earlier build keep their old permissions, so tighten them yourself.

### Compatibility

The plugin is compiled against Velocity API 3.5.1 with `--release 21`, and has been tested on Velocity 3.4.0 and 4.3.1.
It needs a Java 21 or newer runtime.

## Fabric client

Client-side only. Two jars are built; pick the one that matches the client's Minecraft version. Both need Fabric Loader 0.20.1 or newer and Fabric API.

| Jar | Minecraft | Java |
| --- | --- | --- |
| `cryptpacket-fabric-<version>+1.21.jar` | 1.21 through 1.21.11 | 21 or newer |
| `cryptpacket-fabric-<version>+26.jar` | 26.1 through 26.3 | 25 or newer |

1. Build the jar you need and put it in the client's `mods` folder:
   - 26.x: `gradle :fabric:mc-26:build`, output in `fabric/mc-26/build/libs/`.
   - 1.21.x: `gradle :fabric:mc-1.21:remapJar` (or `build`), output in `fabric/mc-1.21/build/libs/`. The jar in `build/devlibs/` is a development jar and must not be distributed.
2. The first time you connect to a server that offers CryptPacket, its key fingerprint is pinned in `config/cryptpacket/trust.json`. Compare it with the fingerprint the server operator published.
3. If a pinned server later offers a different key, the connection is refused and the disconnect screen offers "Trust the new key..." behind a confirmation. The button stays available for 10 minutes after the refusal. Accept only a fingerprint the operator announced. After you accept, the same button reconnects with the server-list entry that was refused (it is disabled when the connection had no entry; use the server list then). The same button appears when a pinned server starts using a suite you have no pin for (for example after the operator changed `suites`); the dialog then shows no pinned key for that suite.
4. If a pinned server stops encrypting, the connection is refused.
5. If `trust.json` or `cryptpacket.json` cannot be read, connections are refused until the file is fixed. The files are never overwritten or treated as empty. Connections to this machine (singleplayer and loopback addresses such as `localhost`) are still allowed, without encryption; LAN addresses are refused like any other server.

Pins are keyed by the address typed in the server list (`host:port`, lower case, default port 25565), so the same server under another name is a separate pin. A connection without a server-list entry uses the host name it was opened with. Several clients may share one config directory: every change re-reads `trust.json` under a lock (`trust.json.lock`), so pins made by another client are kept.

The debug screen (F3) shows `CryptPacket: encrypted (<suite>)` or `CryptPacket: not encrypted` in the left column, below the version line. Singleplayer worlds show nothing. The line is added by a mixin that is not required: if a Minecraft release changes that part of the debug screen, only the line is lost.

`config/cryptpacket.json` is optional (these are the defaults):

```json
{"trustOnFirstUse": true, "suites": ["noise-nx-25519-chachapoly-sha256", "noise-nx-25519-aesgcm-sha256"]}
```

With `trustOnFirstUse` set to `false`, unknown servers are not pinned automatically; add the fingerprint to `trust.json` yourself before connecting:

```json
{"version": 1, "servers": {"play.example.com:25565": {"noise-nx-25519-chachapoly-sha256": "SHA256:..."}}}
```

### Verified versions

All of these ran on a real client against the Docker stack with a fake session server.

Full check (the 13 checks of `integration/verify-fabric.ps1`):

- The `+1.21` jar on Minecraft 1.21.4, 1.21.8 and 1.21.11, in a production-like runtime: the official obfuscated client with intermediary mappings and the mod loaded as a jar with its dependencies nested (jar-in-jar). The 1.21.4 run used Velocity 3.4.0, the others Velocity 4.3.1.
- The `+26` jar on Minecraft 26.1 and 26.3, on development clients.

Short check (`integration/smoke-fabric.ps1`: the client starts, negotiates encryption and joins the world through the proxy), production-like runtime:

- The `+1.21` jar on every release from 1.21 through 1.21.10 (1.21, 1.21.1 to 1.21.7, 1.21.9 and 1.21.10), which together with the full checks covers 1.21 through 1.21.11.
- The `+26` jar on 26.1, 26.1.1, 26.1.2 and 26.2 (one jar compiled against 26.1).

The 26.3 production-like client crashed at startup on the test machine in about half of the launches, with and without CryptPacket (native access violations), so that mode could not be run to completion in one go; every scenario that did start passed.

A client without any mod (Fabric Loader only) joins a proxy that has the plugin installed: checked on 1.21.8 (`smoke-fabric.ps1 -Mode vanilla`).

Not verified:

- Real Mojang authentication (the tests used a fake session server).
- Launchers such as the official launcher or Prism.
- Coexistence with other mods.
- Approving a changed key, approving a suite change and the automatic reconnect were clicked through by hand on 26.3 (the suite change with AES-GCM), and on 1.21.11 for the key change; cancelling the countdown by leaving the screen on 26.3 only.

## Limits

- Closing a connection is not authenticated. Someone on the path can end a connection early, which the client sees as a lost connection, exactly as with an unencrypted one (they could always reset the TCP connection). They cannot alter, reorder or inject data.
- Each Minecraft packet is sealed as its own record (2 bytes length + 16 bytes tag). On one core with Java 21, sealing and opening 1 KiB records runs at about 300 MB/s (about 3.4 µs per record), and small records at about 1 µs.

## Testing

- `gradle build` runs the unit tests of every module.
- `integration/verify-velocity.ps1` runs the Velocity plugin against real proxies and backends in Docker (requires Docker Desktop).
- `integration/verify-fabric.ps1` launches a real Minecraft client against the same Docker stack (requires Docker Desktop; takes several minutes). Parameters:
  - `-Project`: Gradle project of the client (default `:fabric:mc-26`; use `:fabric:mc-1.21` for the 1.21.x jar).
  - `-McVersion`: Minecraft version of the client and the backend server (default: 26.3; always set it for the 1.21.x jar).
  - `-Task`: Gradle task that launches the client (default `runClient`; `runProductionClient` runs a prebuilt jar in a production-like runtime).
  - `-GradleArgs`: extra Gradle arguments.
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

GPL-3.0-only; see `LICENSE`. The Velocity jar bundles NightConfig (LGPL-3.0), see `THIRD-PARTY-NOTICES.md`.
