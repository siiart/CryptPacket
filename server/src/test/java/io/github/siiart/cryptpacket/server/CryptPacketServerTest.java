package io.github.siiart.cryptpacket.server;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.file.Path;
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

    @Test
    void announcesNothingWhenTurnedOff() throws Exception {
        CryptPacketServer state = CryptPacketServer.create(PluginConfig.of(null, null, false), directory);
        assertEquals(List.of(), state.advertisedKeys());
    }
}
