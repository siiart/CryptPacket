[Modrinth](https://modrinth.com/plugin/cryptpacket)
|
[CurseForge](https://curseforge.com/minecraft/mc-mods/cryptpacket)
|
[Github](https://github.com/siiart/CryptPacket)

# CryptPacket

Authenticated encryption between Minecraft Java clients and a server or proxy.

CryptPacket exchanges keys at login, by default with a post-quantum X25519+ML-KEM-768 hybrid, then encrypts and authenticates every packet.
It is meant to be stronger than Java Edition's own encryption, which relies on RSA-1024 and cannot detect tampering.

Players without the mod can still join, unless the server turns on `require-encryption`.

## How it works

- The handshake is [Noise NX](https://noiseprotocol.org/) with X25519 and SHA-256. Records are sealed with ChaCha20-Poly1305 or AES-256-GCM.
- With the hybrid, traffic recorded today stays secret as long as either X25519 or ML-KEM holds.
- It runs in the login phase, with login plugin messages (`cryptpacket:hello`, `cryptpacket:handshake`). The server software itself never sees it; once it is done, every packet is sealed in a record.
- The client pins the server key on first use, like SSH. After that, a man in the middle cannot swap the key unnoticed. The first connection is only as safe as your check of the fingerprint. A server has one key for all suites, so adding a suite does not ask players to approve anything.
- A client or server that does not know CryptPacket answers "not understood" and the connection continues as normal.
- A pinned server that stops encrypting is refused by the client, so downgrading is not silent. Only the player can allow it, and the choice ends when the server encrypts again.
- Paper, Spigot and BungeeCord have no login-phase API, so the plugin installs a small Netty handler in front of each connection. If hooking fails, logins continue unencrypted, or are refused when `require-encryption` is on.
- A server plugin that cannot start (a mistake in the config, a damaged key file) refuses every login. Logins continue unencrypted only if the config can still be parsed and `require-encryption` is `false` or not set.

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
  - noise-nxhfs-25519+mlkem1024-chachapoly-sha256  # used if a player turned the two above off

# Disconnect clients that do not support CryptPacket.
require-encryption: false
```

(Velocity uses `plugins/cryptpacket/config.toml` with the same two keys.)

The PROXY protocol (HAProxy and other load balancers) can be enabled on Velocity, Paper and BungeeCord.

Keep the files in `keys/` private. Replacing the key makes every client that pinned the old one ask its player to approve the new fingerprint.

## Server configuration

| Server side | Config | Keys |
| --- | --- | --- |
| Velocity | `plugins/cryptpacket/config.toml` | `plugins/cryptpacket/keys/` |
| Paper, Spigot, Bukkit, Folia | `plugins/CryptPacket/config.yml` | `plugins/CryptPacket/keys/` |
| BungeeCord | `plugins/CryptPacket/config.yml` | `plugins/CryptPacket/keys/` |

**Suites**:

| Suite id | Key exchange | Cipher |
| --- | --- | --- |
| `noise-nxhfs-25519+mlkem768-chachapoly-sha256` | X25519 + ML-KEM-768 | ChaCha20-Poly1305 |
| `noise-nxhfs-25519+mlkem768-aesgcm-sha256` | X25519 + ML-KEM-768 | AES-256-GCM |
| `noise-nx-25519-chachapoly-sha256` | X25519 | ChaCha20-Poly1305 |
| `noise-nx-25519-aesgcm-sha256` | X25519 | AES-256-GCM |
| `noise-nxhfs-25519+mlkem1024-chachapoly-sha256` | X25519 + ML-KEM-1024 | ChaCha20-Poly1305 |
| `noise-nxhfs-25519+mlkem1024-aesgcm-sha256` | X25519 + ML-KEM-1024 | AES-256-GCM |

Clients accept all six by default. A config file that already exists is not changed. The hybrid suites are Noise `NXhfs`: the extension's `e1` and `ekem1` tokens carry an ML-KEM public key and ciphertext, which adds about 1.2 KB (ML-KEM-768) or 1.6 KB (ML-KEM-1024) to each direction of every login. Packets after the login are the same size with every suite. ML-KEM comes from Bouncy Castle (bundled), because Java 21 has none.

New key files are readable only by their owner (mode `rw-------`; on Windows the ACL is reduced to the creating user). Files created by an earlier build keep their old permissions, so tighten them yourself.

## Limits

- Closing a connection is not authenticated. Someone on the path can end a connection early, as they always could with a TCP reset. They cannot alter, reorder or inject data.
- Each packet is its own record (2 bytes length + 16 bytes tag), which costs a little bandwidth and CPU.
- The post-quantum part covers secrecy only. The server still proves its identity with X25519, which a large quantum computer could forge.
- The hybrid handshake follows a Noise extension that is not final (KEM-based hybrid forward secrecy, revision 1) and publishes no test vectors.
- Encryption protects data in transit. It does not replace Mojang authentication or a firewall.

---

The rest of this file is reference material: [Building](#building-from-source) · [Velocity](#velocity) · [Paper, Spigot, Bukkit, Folia](#paper-spigot-bukkit-folia) · [BungeeCord](#bungeecord) · [Fabric client](#fabric-client) · [Performance](#performance) · [Testing](#testing) · [License](#license)

## Building from source

| Jar | Command | Output |
| --- | --- | --- |
| Velocity | `gradle :velocity:build` | `velocity/build/libs/` |
| Bukkit family | `gradle :bukkit:jar` | `bukkit/build/libs/` |
| BungeeCord | `gradle :bungee:jar` | `bungee/build/libs/` |
| Fabric 26.x | `gradle :fabric:mc-26:build` | `fabric/mc-26/build/libs/` |
| Fabric 1.21.x | `gradle :fabric:mc-1.21:remapJar` (or `build`) | `fabric/mc-1.21/build/libs/` |

The jar in `fabric/mc-1.21/build/devlibs/` is a development jar and must not be distributed.

## Velocity

```toml
# Suites offered to clients, in order of preference.
suites = ["noise-nxhfs-25519+mlkem768-chachapoly-sha256", "noise-nx-25519-chachapoly-sha256", "noise-nxhfs-25519+mlkem1024-chachapoly-sha256"]

# Disconnect clients that do not support CryptPacket.
require-encryption = false
```

`/cryptpacket info` prints the fingerprints together with the current `require-encryption` value.

The plugin is compiled against Velocity API 3.5.1 with `--release 21`. It needs a Java 21 or newer runtime.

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
- **Key exchange**: X25519+ML-KEM-768, X25519 and X25519+ML-KEM-1024, each switching both of its ciphers (ChaCha20-Poly1305 and AES-256-GCM); at least one stays on. To accept only one cipher, edit the file; the screen then shows `partly`. The order is the server's: the client takes the first offered suite that it accepts. If a server offers suites this version knows but all of them are off, the connection is refused with their names. If it offers only suites unknown to this version, an unpinned server is joined without CryptPacket encryption (the log says `event=unencrypted_fallback`) and a pinned one is refused.

**Unreadable files**: if `trust.json` or `cryptpacket.json` cannot be read, connections are refused until the file is fixed. The files are never overwritten or treated as empty. Connections to this machine (singleplayer and loopback addresses such as `localhost`) are still allowed, without encryption; LAN addresses are refused like any other server.

**Debug screen**: F3 shows `CryptPacket: encrypted (<suite>)`, `CryptPacket: not encrypted` or, when it was turned off in the settings, `CryptPacket: off` in the left column, below the version line. Singleplayer worlds show nothing. The line is added by a mixin that is not required: if a Minecraft release changes that part of the debug screen, only the line is lost.

**Options file**: `config/cryptpacket.json` is optional; the settings screen writes it, or you can by hand while the game is closed (these are the defaults):

```json
{"enabled": true, "trustOnFirstUse": true, "suites": ["noise-nxhfs-25519+mlkem768-chachapoly-sha256", "noise-nxhfs-25519+mlkem768-aesgcm-sha256", "noise-nx-25519-chachapoly-sha256", "noise-nx-25519-aesgcm-sha256", "noise-nxhfs-25519+mlkem1024-chachapoly-sha256", "noise-nxhfs-25519+mlkem1024-aesgcm-sha256"]}
```

With `trustOnFirstUse` set to `false`, unknown servers are not pinned automatically; add the fingerprint to `trust.json` yourself before connecting (one suite is enough, the same key is then accepted for the others):

```json
{"version": 1, "servers": {"play.example.com:25565": {"noise-nx-25519-chachapoly-sha256": "SHA256:..."}}}
```

## Performance

On one core with Java 21, sealing and opening 1 KiB records runs at about 300 MB/s (about 3.4 µs per record), and small records at about 1 µs.

## Testing

Which versions were tested, what has not been verified and how to run the tests: [TESTING.md](TESTING.md).

## License

Copyright (C) 2026 siiart. GPL-3.0-only; see `LICENSE`. Every jar bundles parts of Bouncy Castle (MIT), and the Velocity jar also NightConfig (LGPL-3.0); see `THIRD-PARTY-NOTICES.md`.
