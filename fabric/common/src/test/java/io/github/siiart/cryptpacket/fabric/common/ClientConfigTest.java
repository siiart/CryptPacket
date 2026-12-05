package io.github.siiart.cryptpacket.fabric.common;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.siiart.cryptpacket.core.suite.NoiseNxSuite;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ClientConfigTest {

    @TempDir
    Path directory;

    @Test
    void missingFileGivesDefaults() throws IOException {
        ClientConfig config = ClientConfig.load(directory.resolve("cryptpacket.json"));
        assertEquals(List.of(NoiseNxSuite.HYBRID_ID, NoiseNxSuite.HYBRID_AES_GCM_ID, NoiseNxSuite.DEFAULT_ID,
                NoiseNxSuite.AES_GCM_ID, NoiseNxSuite.HYBRID_1024_ID, NoiseNxSuite.HYBRID_1024_AES_GCM_ID),
                config.suites());
        assertTrue(config.trustOnFirstUse());
    }

    @Test
    void readsValues() throws IOException {
        Path file = directory.resolve("cryptpacket.json");
        Files.writeString(file, "{\"trustOnFirstUse\":false,\"suites\":[\"noise-nx-test-a\"]}");
        ClientConfig config = ClientConfig.load(file);
        assertFalse(config.trustOnFirstUse());
        assertEquals(List.of("noise-nx-test-a"), config.suites());
    }

    @Test
    void partialFileKeepsDefaultsForTheRest() throws IOException {
        Path file = directory.resolve("cryptpacket.json");
        Files.writeString(file, "{\"trustOnFirstUse\":false}");
        ClientConfig config = ClientConfig.load(file);
        assertEquals(List.of(NoiseNxSuite.HYBRID_ID, NoiseNxSuite.HYBRID_AES_GCM_ID, NoiseNxSuite.DEFAULT_ID,
                NoiseNxSuite.AES_GCM_ID, NoiseNxSuite.HYBRID_1024_ID, NoiseNxSuite.HYBRID_1024_AES_GCM_ID),
                config.suites());
        assertFalse(config.trustOnFirstUse());
    }

    @Test
    void rejectsMalformedContent() throws IOException {
        Path file = directory.resolve("cryptpacket.json");
        Files.writeString(file, "{ nope");
        assertThrows(IOException.class, () -> ClientConfig.load(file));
        Files.writeString(file, "{\"suites\":[]}");
        assertThrows(IOException.class, () -> ClientConfig.load(file));
        Files.writeString(file, "{\"trustOnFirstUse\":\"yes\"}");
        assertThrows(IOException.class, () -> ClientConfig.load(file));
    }
}
