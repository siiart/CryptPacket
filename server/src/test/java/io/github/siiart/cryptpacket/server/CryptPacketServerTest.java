package io.github.siiart.cryptpacket.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CryptPacketServerTest {

    @TempDir
    Path directory;

    /** Suites that share the identity key have one fingerprint, which a ping needs to name only once. */
    @Test
    void announcesEachKeyFingerprintOnce() throws Exception {
        CryptPacketServer state = CryptPacketServer.create(PluginConfig.of(null, null, null), directory);
        assertEquals(state.fingerprints().values().stream().distinct().toList(), state.advertisedKeys());
        assertEquals(1, state.advertisedKeys().size());
    }

    /** A changed identity setting must neither stop the server nor change the key players pinned. */
    @Test
    void aChangedIdentitySettingKeepsTheKeyFileAndWarns() throws Exception {
        CryptPacketServer first = CryptPacketServer.create(PluginConfig.of(null, null, null), directory);
        Path file = directory.resolve("keys").resolve("identity.key");
        String before = Files.readString(file);

        List<String> warnings = new ArrayList<>();
        CryptPacketServer second = CryptPacketServer.create(PluginConfig.of(null, null, null, "ed25519"), directory,
                warnings::add);

        assertEquals(first.fingerprints(), second.fingerprints());
        assertEquals("ml-dsa-65", second.identity());
        assertEquals(before, Files.readString(file));
        assertEquals(1, warnings.size());
        assertTrue(warnings.get(0).contains("identity.key"), warnings.get(0));
    }

    @Test
    void announcesNothingWhenTurnedOff() throws Exception {
        CryptPacketServer state = CryptPacketServer.create(PluginConfig.of(null, null, false), directory);
        assertEquals(List.of(), state.advertisedKeys());
    }
}
