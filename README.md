# CryptPacket

Authenticated encryption between Minecraft Java clients and a Velocity proxy.
Vanilla clients keep working: they are connected without CryptPacket unless the server requires it.

The Fabric client mod is not released yet. Until it is, only the Velocity plugin is usable, and clients
without the mod connect unencrypted (or are refused when `require-encryption = true`).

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
