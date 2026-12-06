package io.github.siiart.cryptpacket.fabric.common;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.siiart.cryptpacket.core.suite.NoiseNxSuite;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PingMarkTest {

    @TempDir
    Path directory;

    private ClientRuntime runtimeWithAPin() {
        ClientRuntime runtime = ClientRuntime.open(directory);
        runtime.trust().pinIfAbsent("example.org:25565", NoiseNxSuite.DEFAULT_ID, "SHA256:pinned");
        return runtime;
    }

    @Test
    void marksNothingWithoutAClaim() {
        assertEquals(PingMark.NONE, PingMark.of(runtimeWithAPin(), "example.org", null));
    }

    @Test
    void isVerifiedWhenAKeySavedForThatAddressIsNamed() {
        ClientRuntime runtime = runtimeWithAPin();
        List<String> keys = List.of("SHA256:other", "SHA256:pinned");
        assertEquals(PingMark.VERIFIED, PingMark.of(runtime, "example.org", keys));
        assertEquals(PingMark.VERIFIED, PingMark.of(runtime, "Example.org:25565", keys));
        assertEquals(PingMark.UNVERIFIED, PingMark.of(runtime, "example.org:25566", keys));
        assertEquals(PingMark.UNVERIFIED, PingMark.of(runtime, "example.org", List.of("SHA256:other")));
        assertEquals(PingMark.UNVERIFIED, PingMark.of(runtime, "example.org", List.of()));
    }

    @Test
    void isUnverifiedWhenTheSavedKeysCannotBeRead() throws IOException {
        Path trust = directory.resolve("cryptpacket").resolve("trust.json");
        Files.createDirectories(trust.getParent());
        Files.writeString(trust, "not json");
        assertEquals(PingMark.UNVERIFIED,
                PingMark.of(ClientRuntime.open(directory), "example.org", List.of("SHA256:pinned")));
    }

    @Test
    void isUnverifiedForAnAddressThatCannotBeRead() {
        assertEquals(PingMark.UNVERIFIED, PingMark.of(runtimeWithAPin(), ":", List.of("SHA256:pinned")));
    }

    @Test
    void marksNothingWhenCryptPacketIsTurnedOff() throws IOException {
        ClientRuntime runtime = runtimeWithAPin();
        runtime.update(runtime.config().withEnabled(false));
        assertEquals(PingMark.NONE, PingMark.of(runtime, "example.org", List.of("SHA256:pinned")));
    }
}
