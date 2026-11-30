# CryptPacket

Authenticated encryption between Minecraft Java clients and a Velocity proxy.
Vanilla clients keep working: they are connected without CryptPacket unless the server requires it.

The Fabric client mod currently supports Minecraft 26.x only (built and tested on 26.3). Support for 1.21.x is planned.
Clients without the mod connect unencrypted (or are refused when `require-encryption = true`).

## Velocity

1. Put `cryptpacket-velocity-0.1.0-SNAPSHOT.jar` (built by `gradle :velocity:build` into `velocity/build/libs/`) in the proxy's `plugins` folder and start the proxy.
2. The proxy logs the key fingerprint of each offered suite. `/cryptpacket info` (permission `cryptpacket.admin`) prints it again, together with the current `require-encryption` value. Publish the fingerprint so players can verify it.
3. Edit `plugins/cryptpacket/config.toml` (created with these defaults on first start) and restart the proxy:

```toml
# Suites offered to clients, in order of preference.
suites = ["noise-nx-25519-chachapoly-sha256"]

# Disconnect clients that do not support CryptPacket.
require-encryption = false
```

`require-encryption = true` disconnects clients without CryptPacket support.

The identity key is stored in `plugins/cryptpacket/keys/`. Keep it private; if it is replaced, clients that pinned the old key will refuse to connect until they approve the new fingerprint.

### Compatibility

The plugin is compiled against Velocity API 3.5.1 with `--release 21`, and has been tested on Velocity 3.4.0 and 4.3.1.
It needs a Java 21 or newer runtime.

## Fabric client

Client-side only. Requirements: Minecraft 26.3.x (the 26.x line; other 26.x releases are not declared compatible yet), Fabric Loader 0.20.1 or newer, Fabric API, Java 25 or newer.

1. Build it with `gradle :fabric:mc-26:build`. The jar is `fabric/mc-26/build/libs/cryptpacket-fabric-26.x-0.1.0-SNAPSHOT.jar`; put it in the client's `mods` folder.
2. The first time you connect to a server that offers CryptPacket, its key fingerprint is pinned in `config/cryptpacket/trust.json`. Compare it with the fingerprint the server operator published.
3. If a pinned server later offers a different key, the connection is refused and the disconnect screen offers "Trust the new key..." behind a confirmation. Accept only a fingerprint the operator announced.
4. If a pinned server stops encrypting, the connection is refused.
5. If `trust.json` or `cryptpacket.json` cannot be read, connections are refused until the file is fixed. The files are never overwritten or treated as empty.

`config/cryptpacket.json` is optional (these are the defaults):

```json
{"trustOnFirstUse": true, "suites": ["noise-nx-25519-chachapoly-sha256"]}
```

With `trustOnFirstUse` set to `false`, unknown servers are not pinned automatically; add the fingerprint to `trust.json` yourself before connecting:

```json
{"version": 1, "servers": {"play.example.com:25565": {"noise-nx-25519-chachapoly-sha256": "SHA256:..."}}}
```

## Testing

- `gradle build` runs the unit tests of every module.
- `integration/verify-velocity.ps1` runs the Velocity plugin against real proxies and backends in Docker (requires Docker Desktop).
- `integration/verify-fabric.ps1` launches a real Minecraft client against the same Docker stack (requires Docker Desktop; takes several minutes).
