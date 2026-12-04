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
3. If the server later presents a different key, the connection is refused. The disconnect screen offers "Trust the new key..." behind a confirmation. Accept only a fingerprint the server operator announced.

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

Keep the files in `keys/` private. Replacing the key makes every client that pinned the old one ask its player to approve the new fingerprint.

## How it works

- The handshake is [Noise NX](https://noiseprotocol.org/) with X25519 and SHA-256. Records are sealed with ChaCha20-Poly1305 or AES-256-GCM.
- With the hybrid, traffic recorded today stays secret as long as either X25519 or ML-KEM-768 holds.
- It runs in the login phase, with login plugin messages (`cryptpacket:hello`, `cryptpacket:handshake`). The server software itself never sees it; once it is done, every packet is sealed in a record.
- The client pins the server key on first use, like SSH. After that, a man in the middle cannot swap the key unnoticed. The first connection is only as safe as your check of the fingerprint. A server has one key for all suites, so adding a suite does not ask players to approve anything.
- A client or server that does not know CryptPacket answers "not understood" and the connection continues as normal.
- A pinned server that stops encrypting is refused by the client, so downgrading is not silent.
- Paper, Spigot and BungeeCord have no login-phase API, so the plugin installs a small Netty handler in front of each connection. If hooking fails, logins continue unencrypted, or are refused when `require-encryption` is on.

## Limits

- Closing a connection is not authenticated. Someone on the path can end a connection early, as they always could with a TCP reset. They cannot alter, reorder or inject data.
- Each packet is its own record (2 bytes length + 16 bytes tag), which costs a little bandwidth and CPU.
- The post-quantum part covers secrecy only. The server still proves its identity with X25519, which a large quantum computer could forge.
- The hybrid handshake follows a Noise extension that is not final (KEM-based hybrid forward secrecy, revision 1) and publishes no test vectors.
- Encryption protects data in transit. It does not replace Mojang authentication or a firewall.

## Links

- Source and issues: https://github.com/siiart/CryptPacket
- Full documentation (all options, verified versions, how to build): [README](https://github.com/siiart/CryptPacket#readme)

## License

Copyright (C) 2026 siiart. GPL-3.0-only.
