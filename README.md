[Modrinth](https://modrinth.com/plugin/cryptpacket)
|
[CurseForge](https://curseforge.com/minecraft/mc-mods/cryptpacket)
|
[Github](https://github.com/siiart/CryptPacket)

# CryptPacket

Authenticated encryption between Minecraft Java clients and servers.

CryptPacket exchanges keys at login, by default with a post-quantum X25519+ML-KEM-768 hybrid, then encrypts and authenticates every packet.
It is meant to be stronger than Java Edition's own encryption, which relies on RSA-1024 and cannot detect tampering.

Players without the mod can still join, unless the server turns on `require-encryption`.

## How it works

- The handshake is [Noise NX](https://noiseprotocol.org/) with X25519 and SHA-256. Records are sealed with ChaCha20-Poly1305 or AES-256-GCM.
- The server proves who it is with a signature over the handshake: ML-DSA-65 by default, which a quantum computer cannot forge. Ed25519, or both, can be chosen in the server config.
- With the hybrid, traffic recorded today stays secret as long as either X25519 or ML-KEM holds.
- It runs in the login phase, with login plugin messages (`cryptpacket:hello`, `cryptpacket:handshake`). The server software itself never sees it; once it is done, every packet is sealed in a record.
- The client pins the server's identity key (its signature keys) on first use, like SSH. After that, a man in the middle cannot swap the key unnoticed. The first connection is only as safe as your check of the fingerprint. A server has one identity for all suites, so adding a suite does not ask players to approve anything.
- A client or server that does not know CryptPacket answers "not understood" and the connection continues as normal.
- A pinned server that stops encrypting is refused by the client, so downgrading is not silent. Only the player can allow it, and the choice ends when the server encrypts again.
- Paper, Spigot and BungeeCord have no login-phase API, so the plugin installs a small Netty handler in front of each connection. If hooking fails, logins continue unencrypted, or are refused when `require-encryption` is on.
- A server plugin that cannot start (a mistake in the config, a damaged key file) refuses every login. Logins continue unencrypted only if the config can still be parsed and `require-encryption` is `false` or not set. A Fabric or NeoForge server stops instead of refusing logins, in the same cases.

## What you need

**Mods**: the same jar works on the client and on a dedicated server.

| Loader | Minecraft | Java | File | Also needs |
| --- | --- | --- | --- | --- |
| Fabric | 1.21 - 1.21.11 | 21+ | `cryptpacket-fabric-<version>+1.21.jar` | Fabric Loader 0.20.1+, Fabric API |
| Fabric | 26.1 - 26.3 | 25+ | `cryptpacket-fabric-<version>+26.jar` | Fabric Loader 0.20.1+, Fabric API |
| NeoForge | 1.21 - 1.21.11 | 21+ | `cryptpacket-neoforge-<version>+1.21.jar` | NeoForge 21.0 - 21.11 |
| NeoForge | 26.1 - 26.3 | 25+ | `cryptpacket-neoforge-<version>+26.jar` | NeoForge 26.1 - 26.3 |

**Server plugins:**

| Server | Minecraft | Java | File |
| --- | --- | --- | --- |
| Bukkit servers (Paper, Spigot, Folia) | 1.17 - 26.3 | 17+ | `cryptpacket-bukkit-<version>.jar` |
| Velocity | Players on 1.13+ | 21+ | `cryptpacket-velocity-<version>.jar` |
| BungeeCord, Waterfall | Players on 1.13+ | 21+ | `cryptpacket-bungee-<version>.jar` |

Install a plugin on the server or proxy that players connect to. Do not put it on a backend that only a proxy connects to.

## For players

1. Put the mod jar for your loader and Minecraft version in `mods/`.
2. Join a server that runs CryptPacket. Its key fingerprint is pinned the first time, and the F3 screen shows `CryptPacket: encrypted (<suite>)`.
3. If the server later presents a different key, the connection is refused. The disconnect screen offers "Trust the new key..." behind a confirmation. Accept only a fingerprint the server operator announced. If a pinned server stops encrypting, the connection is refused too; "Join without encryption..." on that screen lets you in behind a warning, and after that you are not asked again until the server encrypts again.
4. Optionally, open the settings with the "CryptPacket" button on the server list (or from Mod Menu on Fabric, or the Config button of the Mods screen on NeoForge): turn encryption off, or choose which key exchanges to accept (X25519+ML-KEM-768, which servers use as standard, X25519, X25519+ML-KEM-1024). The server decides the cipher used and the priority order. A server that offers only suites you turned off is refused.

In the server list, a server that supports CryptPacket has blue ping bars. Hover over them: the line below the ping time says "CryptPacket (verified)" if the server named a key you have saved for that address, and "CryptPacket (unverified)" otherwise. Neither is a guarantee, because anyone can copy a fingerprint into a ping; the key is checked when you join.

Pins are stored in `config/cryptpacket/trust.json`.

![f3](https://cdn.modrinth.com/data/cached_images/78b462cf9affdeed881609ce42668ce6344cdc65.png)

![server list](https://cdn.modrinth.com/data/cached_images/b1c980598ac85e18c4d1c2f4f9d1b0a72202fe10_0.webp)

![settings](https://cdn.modrinth.com/data/cached_images/36fae90037e43ccc92a8acb01d74d5a22394d756.png)

## For server owners

1. Put the jar in `plugins` (a plugin) or in `mods` (a Fabric or NeoForge server; Fabric also needs Fabric API), and start the server.
2. The log shows the key fingerprint. `/cryptpacket` (permission `cryptpacket.admin`) prints it again; a Fabric or NeoForge server has no command, so read the log. Publish it so players can compare.
3. Optionally edit the config and restart:

```yaml
# Suites offered to clients, in order of preference.
suites:
  - noise-nxhfs-25519+mlkem768-chachapoly-sha256  # post-quantum hybrid
  - noise-nx-25519-chachapoly-sha256
  - noise-nxhfs-25519+mlkem1024-chachapoly-sha256  # used if a player turned the two above off

# Signature algorithm of the server's identity: ml-dsa-65, ed25519, or ml-dsa-65+ed25519.
# Read only when keys/identity.key is created; if the file exists, its keys are kept (with a warning).
# To switch: delete keys/identity.key and restart. Every player is then asked to approve the new key.
identity: ml-dsa-65

# Disconnect clients that do not support CryptPacket.
require-encryption: false

# Let CryptPacket clients show in their server list that this server supports it (blue ping bars).
show-in-server-list: true
```

(Velocity uses `plugins/cryptpacket/config.toml` and a Fabric or NeoForge server `config/cryptpacket/server.toml`, with the same four keys.)

`identity` is the signature algorithm with which the server proves who it is: `ml-dsa-65` (the default, quantum-resistant), `ed25519`, or `ml-dsa-65+ed25519`. With both, the server signs every login twice, and a client accepts the server only if both signatures are valid. ML-DSA-65 adds about 5.3 KB to the server's message in every login (a 1.9 KB public key and a 3.3 KB signature), Ed25519 about 0.1 KB. Packets after the login are not affected.

Keep the files in `keys/` private. Replacing the key makes every client that pinned the old one ask its player to approve the new fingerprint.

`show-in-server-list` adds the server's key fingerprint to the answer to every server list ping, so anyone who pings the server can see that it runs CryptPacket and recognise the same server under another address. The key can already be read by starting a login, but a ping makes it easy to scan for. Set it to `false` to keep the server out of it; players then see ordinary green bars.

The PROXY protocol (HAProxy and other load balancers) can be enabled on Velocity, Paper and BungeeCord.

## Server configuration

| Server side | Config | Keys |
| --- | --- | --- |
| Velocity | `plugins/cryptpacket/config.toml` | `plugins/cryptpacket/keys/` |
| Bukkit servers (Paper, Spigot, Folia) | `plugins/CryptPacket/config.yml` | `plugins/CryptPacket/keys/` |
| BungeeCord | `plugins/CryptPacket/config.yml` | `plugins/CryptPacket/keys/` |
| Fabric / NeoForge server | `config/cryptpacket/server.toml` | `config/cryptpacket/keys/` |

**Suites**:

| Suite id | Key exchange | Cipher |
| --- | --- | --- |
| `noise-nxhfs-25519+mlkem768-chachapoly-sha256` | X25519 + ML-KEM-768 | ChaCha20-Poly1305 |
| `noise-nxhfs-25519+mlkem768-aesgcm-sha256` | X25519 + ML-KEM-768 | AES-256-GCM |
| `noise-nx-25519-chachapoly-sha256` | X25519 | ChaCha20-Poly1305 |
| `noise-nx-25519-aesgcm-sha256` | X25519 | AES-256-GCM |
| `noise-nxhfs-25519+mlkem1024-chachapoly-sha256` | X25519 + ML-KEM-1024 | ChaCha20-Poly1305 |
| `noise-nxhfs-25519+mlkem1024-aesgcm-sha256` | X25519 + ML-KEM-1024 | AES-256-GCM |

Clients accept all six by default. A config file that already exists is not changed. The hybrid suites are Noise `NXhfs`: the extension's `e1` and `ekem1` tokens carry an ML-KEM public key and ciphertext, which adds about 1.2 KB (ML-KEM-768) or 1.6 KB (ML-KEM-1024) to each direction of every login. Packets after the login are the same size with every suite. ML-KEM and the signatures come from Bouncy Castle (bundled), because Java 21 has no ML-KEM and Java 17 no ML-DSA.

New key files are readable only by their owner (mode `rw-------`; on Windows the ACL is reduced to the creating user). Files created by an earlier build keep their old permissions, so tighten them yourself.

## Limits

- Closing a connection is not authenticated. Someone on the path can end a connection early, as they always could with a TCP reset. They cannot alter, reorder or inject data.
- Each packet is its own record (2 bytes length + 16 bytes tag), which costs a little bandwidth and CPU.
- The identity is only as strong as the signature. With the default `ml-dsa-65`, or with both, it holds against a quantum computer; with `identity: ed25519` alone, a large quantum computer could forge it. The signature keys do not change on their own, and a stolen `keys/identity.key` lets anyone pose as the server until it is replaced.
- The hybrid handshake follows a Noise extension that is not final (KEM-based hybrid forward secrecy, revision 1) and publishes no test vectors.
- Encryption protects data in transit. It does not replace Mojang authentication or a firewall.

---

The rest of this file is reference material: [Building](#building-from-source) · [Velocity](#velocity) · [Bukkit servers](#bukkit-servers) · [BungeeCord](#bungeecord) · [Fabric and NeoForge server](#fabric-and-neoforge-server) · [Fabric and NeoForge client](#fabric-and-neoforge-client) · [Performance](#performance) · [Testing](#testing) · [License](#license)

## Building from source

| Jar | Command | Output |
| --- | --- | --- |
| Velocity | `gradle :velocity:build` | `velocity/build/libs/` |
| Bukkit servers | `gradle :bukkit:jar` | `bukkit/build/libs/` |
| BungeeCord | `gradle :bungee:jar` | `bungee/build/libs/` |
| Fabric 26.x | `gradle :fabric:mc-26:build` | `fabric/mc-26/build/libs/` |
| Fabric 1.21.x | `gradle :fabric:mc-1.21:remapJar` (or `build`) | `fabric/mc-1.21/build/libs/` |
| NeoForge 26.x | `gradle :neoforge:mc-26:jar` | `neoforge/mc-26/build/libs/` |
| NeoForge 1.21.x | `gradle :neoforge:mc-1.21:jar` | `neoforge/mc-1.21/build/libs/` |

The jar in `fabric/mc-1.21/build/devlibs/` is a development jar and must not be distributed.

## Velocity

```toml
# Suites offered to clients, in order of preference.
suites = ["noise-nxhfs-25519+mlkem768-chachapoly-sha256", "noise-nx-25519-chachapoly-sha256", "noise-nxhfs-25519+mlkem1024-chachapoly-sha256"]

# Signature algorithm of the server's identity: "ml-dsa-65", "ed25519" or "ml-dsa-65+ed25519".
# Read only when keys/identity.key is created; if the file exists, its keys are kept (with a warning).
# To switch: delete keys/identity.key and restart. Every player is then asked to approve the new key.
identity = "ml-dsa-65"

# Disconnect clients that do not support CryptPacket.
require-encryption = false

# Let CryptPacket clients show in their server list that this server supports it (blue ping bars).
show-in-server-list = true
```

`/cryptpacket` prints the identity algorithms in use and the current `require-encryption` value, then the fingerprints. The algorithms come from `keys/identity.key`, so they differ from the config when the config was changed after the file was created.

The plugin is compiled against Velocity API 3.5.1 with `--release 21`. It needs a Java 21 or newer runtime.

## Bukkit servers

For Paper, Spigot, Folia, Purpur and other Bukkit-based servers. `cryptpacket.admin` is granted to operators by default.

Neither Bukkit nor Paper offers a hook into the login phase, so the plugin installs its own Netty handler at the head of every connection the server accepts. The handler holds back the handshake and login start packets, runs the negotiation with login plugin messages (Minecraft 1.13 and newer), and then hands the held packets to the server unchanged; the server never sees the negotiation. Status pings are passed through, and the answer gets the mark of `show-in-server-list`. This reaches into the server's internals: the list of listening channels is found by its type, and a server version where that fails logs an error. If that happens, logins continue unencrypted, or are refused when `require-encryption` is `true`.

The jar needs Java 17 or newer (it is compiled with `--release 17`). It is built against the Spigot 1.21 API and declares `api-version: 1.13`. Servers older than 1.17 run on Java 8 or 11 and cannot load it. It was run on Paper 1.17.1, 1.18.2, 1.19, 1.19.2, 1.19.4, 1.20.4, 1.21.8 and 26.3 (Java 17 for the first six, 21 and 25 for the others).

**Behind a proxy**: do not install the plugin on a backend server that only the proxy connects to, and never set `require-encryption: true` there. The proxy cannot negotiate encryption with a backend (it answers the query with "not understood"), so every player would be refused. Install it on the proxy, or on a server players connect to directly.

## BungeeCord

`/cryptpacket` prints the fingerprints again (permission `cryptpacket.admin`).

The plugin uses the BungeeCord API `ProxyServer.Unsafe#setFrontendChannelInitializer` to put the same login handler in front of every client connection, so it needs a BungeeCord build that has this API (compiled against `1.21-R0.4`). On a build without it, the plugin logs an error and logins continue unencrypted, or are refused when `require-encryption` is `true`. Java 21 or newer is required.

## Fabric and NeoForge server

The jar is the same as the client's. On a dedicated server the mod puts the same Netty handler in front of every connection as the Paper plugin does (see above); it changes no Minecraft class, and finds the server's list of listening channels by its type. A single-player world or a LAN game does not use it.

- `config/cryptpacket/server.toml` is written on the first start, and the keys are kept in `config/cryptpacket/keys/`. The fingerprints are in the log; there is no `/cryptpacket`.
- If the config cannot be read, or the connections cannot be hooked, and encryption is, or may be, required, the server stops rather than let players in unencrypted. Otherwise an error is logged and logins continue unencrypted.
- The warning about proxies under [Bukkit servers](#bukkit-servers) applies too: do not install it on a backend that only a proxy connects to.
- Fabric needs Fabric API. NeoForge needs no other mod; the libraries are copied into the jar.
- NeoForge has no API for the messages of the login phase, so the NeoForge jars connect the same code with Mixins. NeoForge runs the game with the names of its Minecraft version, which Fabric hides, so the 1.21 jar avoids the classes and methods that were renamed inside 1.21.x (the name class is ResourceLocation, then Identifier from 1.21.11); the 26.x game uses one set of names throughout. Forge is not supported. See [TESTING.md](TESTING.md) for what has been run.

## Fabric and NeoForge client

Everything below is about the client, on Fabric and on NeoForge. Pick the jar that matches the client's Minecraft version (see [What you need](#what-you-need)). Everyday use is described in [For players](#for-players); the details are below.

### Pins and key changes

Compare the fingerprint pinned on the first connection with the one the server operator published.

- A pin belongs to the address typed in the server list (`host:port`, lower case, default port 25565), so the same server under another name is a separate pin. Without a server-list entry, the host name used to open the connection counts.
- After a refusal, "Trust the new key..." is available for 10 minutes. Once you accept, the same button reconnects. If the connection had no server-list entry, it is disabled; use the server list.
- The button also appears when a pinned server uses a suite you have no pin for and presents a different key.
- Approving a key drops the server's other pins, so the replaced key is not accepted under any suite.
- Several clients may share one config directory without losing each other's pins.

### When a server stops encrypting

A pinned server that does not encrypt is refused. "Join without encryption..." on that screen reconnects after a warning.

> **Use it only if you believe the server really stopped using CryptPacket.** An attacker who strips the layer looks exactly the same, and is not reported again.

- Once that join succeeds, the server goes on the `plaintext` list in `trust.json` and is joined without asking. Remove the address from the list to be asked again.
- The pin is kept. When the server offers CryptPacket again, it leaves the list: the same key is accepted, a different one needs approval.
- The button is not shown when the trust data is unreadable or the connection had no server-list entry.

### Server list

A server whose ping carries the CryptPacket mark gets blue ping bars. Only the green of the game's bars is replaced, so the number of lit bars still shows the ping time, and a failed ping looks as before. The mark is `"cryptpacket":{"keys":[...]}` in the status response, which other clients ignore. The client colours the bars with copies of the game's sprites that it makes itself when the game loads its textures; no image of the game is included in the jar.

- "(verified)": the ping names a key that is saved for the address typed in the server list. "(unverified)": it names none, or none that is saved.
- Nothing is shown while CryptPacket is turned off in the settings, for a server that fails to answer, or when the saved keys cannot be read. A change in the settings applies to entries when they are refreshed.

### Settings

Open them with the "CryptPacket" button in the top right corner of the server list, or, on Fabric, from [Mod Menu](https://modrinth.com/mod/modmenu) if you have it (not required), and on NeoForge from the Config button of the Mods screen. They are saved when you leave the screen and apply from the next connection.

| Setting | What it does |
| --- | --- |
| Encryption | Off makes the client behave as if the mod were not installed: servers that require encryption refuse it, and pinned servers that do not encrypt are no longer refused. Turning it off asks for confirmation. Pins are kept. |
| Key exchange | X25519+ML-KEM-768, X25519 and X25519+ML-KEM-1024. Each switches both of its ciphers (ChaCha20-Poly1305 and AES-256-GCM). At least one stays on. |

The server decides the order: the client takes the first offered suite that it accepts.

- If every suite the server offers that this version knows is turned off, the connection is refused and they are named.
- If the server offers only suites unknown to this version, a pinned server is refused. An unpinned one is joined without CryptPacket encryption (the log says `event=unencrypted_fallback`).

### Debug screen

F3 shows `CryptPacket: encrypted (<suite>)`, `CryptPacket: not encrypted` or `CryptPacket: off` (turned off in the settings), below the version line. Singleplayer worlds show nothing.

### Files

| File | Contents |
| --- | --- |
| `config/cryptpacket/trust.json` | Pins and the `plaintext` list |
| `config/cryptpacket.json` | Settings (optional) |

If either file cannot be read, connections are refused until it is fixed; it is never overwritten or treated as empty. Only connections to this machine (singleplayer, and loopback addresses such as `localhost`) are still allowed, without encryption. LAN addresses are refused like any other server.

The settings screen writes `config/cryptpacket.json`, or you can edit it while the game is closed. The defaults:

```json
{
  "enabled": true,
  "trustOnFirstUse": true,
  "suites": [
    "noise-nxhfs-25519+mlkem768-chachapoly-sha256",
    "noise-nxhfs-25519+mlkem768-aesgcm-sha256",
    "noise-nx-25519-chachapoly-sha256",
    "noise-nx-25519-aesgcm-sha256",
    "noise-nxhfs-25519+mlkem1024-chachapoly-sha256",
    "noise-nxhfs-25519+mlkem1024-aesgcm-sha256"
  ]
}
```

- To accept only one cipher of a key exchange, edit `suites`; the settings screen then shows `partly`.
- With `trustOnFirstUse` set to `false`, unknown servers are not pinned automatically. Add the fingerprint to `trust.json` before connecting; one suite is enough, and the same key is then accepted for the others:

```json
{"version": 1, "servers": {"play.example.com:25565": {"noise-nx-25519-chachapoly-sha256": "SHA256:..."}}}
```

## Performance

On one core with Java 21, sealing and opening 1 KiB records runs at about 300 MB/s (about 3.4 µs per record), and small records at about 1 µs.

## Testing

Which versions were tested, what has not been verified and how to run the tests: [TESTING.md](TESTING.md).

## License

Copyright (C) 2026 siiart. GPL-3.0-only; see `LICENSE`. Every jar bundles parts of Bouncy Castle (MIT), and the Velocity jar and the Fabric jars also NightConfig (LGPL-3.0); see `THIRD-PARTY-NOTICES.md`.
