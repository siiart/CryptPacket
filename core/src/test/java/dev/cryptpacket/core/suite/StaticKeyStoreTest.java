package dev.cryptpacket.core.suite;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.cryptpacket.core.crypto.X25519;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class StaticKeyStoreTest {

    @TempDir
    Path directory;

    @Test
    void createsKeyOnFirstUseAndReloadsIt() {
        NoiseNxSuite suite = new NoiseNxSuite();
        StaticKey created = new StaticKeyStore(directory.resolve("keys")).identityFor(suite);

        assertTrue(Files.exists(directory.resolve("keys").resolve(suite.id() + ".key")));
        StaticKey reloaded = new StaticKeyStore(directory.resolve("keys")).identityFor(suite);
        assertArrayEquals(created.privateKey(), reloaded.privateKey());
        assertArrayEquals(created.publicKey(), reloaded.publicKey());
        assertArrayEquals(X25519.fromPrivate(created.privateKey()).publicKey(), created.publicKey());
    }

    @Test
    void keepsSeparateKeysPerSuite() {
        StaticKeyStore store = new StaticKeyStore(directory);
        StaticKey first = store.identityFor(new NoiseNxSuite("noise-nx-test-a"));
        StaticKey second = store.identityFor(new NoiseNxSuite("noise-nx-test-b"));
        assertTrue(!java.util.Arrays.equals(first.privateKey(), second.privateKey()));
    }
}
