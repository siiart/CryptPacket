package io.github.siiart.cryptpacket.fabric.common;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.siiart.cryptpacket.core.suite.NoiseNxSuite;
import io.github.siiart.cryptpacket.fabric.common.ClientConfig.KeyExchange;
import io.netty.channel.embedded.EmbeddedChannel;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** What the settings screen changes: the switch, the suites, and the file they are saved in. */
class ClientSettingsTest {

    @TempDir
    Path directory;

    @Test
    void isEnabledUnlessTheFileSaysOtherwise() throws IOException {
        Path file = directory.resolve("cryptpacket.json");
        assertTrue(ClientConfig.load(file).enabled());
        Files.writeString(file, "{}");
        assertTrue(ClientConfig.load(file).enabled());
        Files.writeString(file, "{\"enabled\":false}");
        assertFalse(ClientConfig.load(file).enabled());
        Files.writeString(file, "{\"enabled\":\"no\"}");
        assertThrows(IOException.class, () -> ClientConfig.load(file));
    }

    @Test
    void savedSettingsAreReadBack() throws IOException {
        Path file = directory.resolve("sub").resolve("cryptpacket.json");
        ClientConfig config = ClientConfig.defaults().withEnabled(false).with(KeyExchange.X25519, false);
        config.save(file);
        assertEquals(config, ClientConfig.load(file));
    }

    @Test
    void savingKeepsEntriesItDoesNotKnow() throws IOException {
        Path file = directory.resolve("cryptpacket.json");
        Files.writeString(file, "{\"future\":1,\"trustOnFirstUse\":false}");
        ClientConfig.load(file).withEnabled(false).save(file);
        String text = Files.readString(file);
        assertTrue(text.contains("\"future\""), text);
        assertFalse(ClientConfig.load(file).trustOnFirstUse());
    }

    @Test
    void aKeyExchangeSwitchesBothOfItsCiphers() {
        ClientConfig off = ClientConfig.defaults().with(KeyExchange.HYBRID, false);
        assertEquals(List.of(NoiseNxSuite.DEFAULT_ID, NoiseNxSuite.AES_GCM_ID, NoiseNxSuite.HYBRID_1024_ID,
                NoiseNxSuite.HYBRID_1024_AES_GCM_ID), off.suites());
        assertFalse(off.allows(KeyExchange.HYBRID));
        assertEquals(ClientConfig.defaults(), off.with(KeyExchange.HYBRID, true));
    }

    /** The order of the buttons: the standard one first, the larger one last. */
    @Test
    void listsTheStandardKeyExchangeFirstAndTheLargestLast() {
        assertEquals(List.of(KeyExchange.HYBRID, KeyExchange.X25519, KeyExchange.HYBRID_1024),
                List.of(KeyExchange.values()));
        assertEquals("X25519+ML-KEM-1024", KeyExchange.HYBRID_1024.label());
        assertTrue(ClientConfig.defaults().allowsAll(KeyExchange.HYBRID_1024));
    }

    @Test
    void aFileEditedByHandCanAllowOneCipherOfAKeyExchange() {
        ClientConfig partial = new ClientConfig(List.of(NoiseNxSuite.HYBRID_ID), true, true);
        assertTrue(partial.allows(KeyExchange.HYBRID));
        assertFalse(partial.allowsAll(KeyExchange.HYBRID));
        assertTrue(partial.with(KeyExchange.HYBRID, true).allowsAll(KeyExchange.HYBRID));
    }

    @Test
    void theLastKeyExchangeCannotBeSwitchedOff() {
        ClientConfig one = new ClientConfig(List.of(NoiseNxSuite.DEFAULT_ID, "noise-nx-unknown"), true, true);
        assertFalse(one.canSwitchOff(KeyExchange.X25519));
        assertEquals(one, one.with(KeyExchange.X25519, false));
        assertTrue(ClientConfig.defaults().canSwitchOff(KeyExchange.X25519));
    }

    @Test
    void switchingKeepsSuitesThisVersionDoesNotKnow() {
        ClientConfig config = new ClientConfig(List.of("noise-nx-unknown", NoiseNxSuite.DEFAULT_ID), true, true)
                .with(KeyExchange.HYBRID, true);
        assertEquals(List.of(NoiseNxSuite.HYBRID_ID, NoiseNxSuite.HYBRID_AES_GCM_ID, NoiseNxSuite.DEFAULT_ID,
                "noise-nx-unknown"), config.suites());
    }

    @Test
    void anUpdateIsSavedAndUsedByTheNextConnection() throws IOException {
        ClientRuntime runtime = ClientRuntime.open(directory);
        assertTrue(runtime.config().enabled());

        runtime.update(runtime.config().withEnabled(false));

        assertFalse(runtime.config().enabled());
        assertFalse(ClientRuntime.open(directory).config().enabled());
    }

    @Test
    void anUnreadableFileIsNeverOverwritten() throws IOException {
        Path file = directory.resolve("cryptpacket.json");
        Files.writeString(file, "{ nope");
        ClientRuntime runtime = ClientRuntime.open(directory);

        assertTrue(runtime.configError().isPresent());
        assertTrue(runtime.blockedReason().isPresent());
        assertThrows(IllegalStateException.class, () -> runtime.update(ClientConfig.defaults()));
        assertEquals("{ nope", Files.readString(file));
    }

    @Test
    void theSwitchIsDecidedOncePerConnection() {
        EmbeddedChannel channel = new EmbeddedChannel();
        assertFalse(ConnectionSwitch.isOff(channel));
        ConnectionSwitch.decide(channel, false);
        assertTrue(ConnectionSwitch.isOff(channel));
        ConnectionSwitch.decide(channel, true);
        assertFalse(ConnectionSwitch.isOff(channel));
    }
}
