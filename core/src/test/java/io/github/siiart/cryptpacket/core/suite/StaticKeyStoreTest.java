package io.github.siiart.cryptpacket.core.suite;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.siiart.cryptpacket.core.identity.IdentityAlgorithm;
import io.github.siiart.cryptpacket.core.identity.IdentityKeys;
import java.io.IOException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclFileAttributeView;
import java.nio.file.attribute.PosixFilePermissions;
import java.nio.file.attribute.UserPrincipal;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class StaticKeyStoreTest {

    @TempDir
    Path directory;

    @Test
    void createsKeyOnFirstUseAndReloadsIt() {
        NoiseNxSuite suite = new NoiseNxSuite();
        StaticKey created = new StaticKeyStore(directory.resolve("keys")).identityFor(suite);

        assertTrue(Files.exists(directory.resolve("keys").resolve("identity.key")));
        StaticKey reloaded = new StaticKeyStore(directory.resolve("keys")).identityFor(suite);
        assertArrayEquals(created.privateKey(), reloaded.privateKey());
        assertArrayEquals(created.publicKey(), reloaded.publicKey());
        assertArrayEquals(IdentityKeys.fromSecret(created.privateKey()).publicKey(), created.publicKey());
    }

    @Test
    void createsTheAlgorithmsItWasGivenAndKeepsThemOnReload() {
        Path keys = directory.resolve("keys");
        List<IdentityAlgorithm> both = IdentityAlgorithm.parse("ed25519+ml-dsa-65");
        StaticKey created = new StaticKeyStore(keys, both).identityFor(new NoiseNxSuite());
        assertEquals(both, IdentityKeys.algorithms(created.privateKey()));

        StaticKey reloaded = new StaticKeyStore(keys, both).identityFor(new NoiseNxSuite());
        assertArrayEquals(created.privateKey(), reloaded.privateKey());
    }

    @Test
    void aKeyFileWithOtherAlgorithmsIsUsedAsItIsWithAWarning() throws IOException {
        Path keys = directory.resolve("keys");
        StaticKey created = new StaticKeyStore(keys).identityFor(new NoiseNxSuite());
        Path file = keys.resolve("identity.key");
        String before = Files.readString(file);

        List<String> warnings = new ArrayList<>();
        StaticKey used = new StaticKeyStore(keys, IdentityAlgorithm.parse("ed25519"), warnings::add)
                .identityFor(new NoiseNxSuite());

        assertArrayEquals(created.privateKey(), used.privateKey());
        assertEquals(1, warnings.size());
        assertTrue(warnings.get(0).contains("ml-dsa-65") && warnings.get(0).contains("ed25519"), warnings.get(0));
        assertEquals(before, Files.readString(file));
    }

    @Test
    void aKeyFileWithTheConfiguredAlgorithmsWarnsOfNothing() {
        Path keys = directory.resolve("keys");
        new StaticKeyStore(keys).identityFor(new NoiseNxSuite());

        List<String> warnings = new ArrayList<>();
        new StaticKeyStore(keys, IdentityAlgorithm.DEFAULT, warnings::add).identityFor(new NoiseNxSuite());

        assertEquals(List.of(), warnings);
    }

    @Test
    void aDeletedKeyFileIsCreatedAgainWithTheConfiguredAlgorithms() throws IOException {
        Path keys = directory.resolve("keys");
        new StaticKeyStore(keys).identityFor(new NoiseNxSuite());
        Files.delete(keys.resolve("identity.key"));

        StaticKey again = new StaticKeyStore(keys, IdentityAlgorithm.parse("ed25519")).identityFor(new NoiseNxSuite());

        assertEquals(IdentityAlgorithm.parse("ed25519"), IdentityKeys.algorithms(again.privateKey()));
    }

    @Test
    void sharesOneKeyBetweenSuitesOfTheSameIdentityType() {
        StaticKey first = new StaticKeyStore(directory).identityFor(new NoiseNxSuite());
        StaticKey second = new StaticKeyStore(directory).identityFor(NoiseNxSuite.hybridAesGcm());
        assertArrayEquals(first.privateKey(), second.privateKey());
    }

    @Test
    void derivesTheLoadedPublicKeyFromThePrivateKey() throws IOException {
        NoiseNxSuite suite = new NoiseNxSuite();
        Path keys = directory.resolve("keys");
        StaticKey created = new StaticKeyStore(keys).identityFor(suite);
        Path file = keys.resolve("identity.key");
        Files.writeString(file, Files.readString(file).replaceAll("(?m)^public=.*$", "public=AAAA"));

        StaticKey reloaded = new StaticKeyStore(keys).identityFor(suite);

        assertArrayEquals(created.publicKey(), reloaded.publicKey());
    }

    @Test
    void rejectsAKeyFileWithoutAPrivateLine() throws IOException {
        NoiseNxSuite suite = new NoiseNxSuite();
        Path keys = directory.resolve("keys");
        Files.createDirectories(keys);
        Files.writeString(keys.resolve("identity.key"), "garbage\n");

        assertThrows(IllegalStateException.class, () -> new StaticKeyStore(keys).identityFor(suite));
    }

    @Test
    void theKeyFileIsReadableOnlyByItsOwner() throws IOException {
        NoiseNxSuite suite = new NoiseNxSuite();
        Path keys = directory.resolve("keys");
        new StaticKeyStore(keys).identityFor(suite);
        Path file = keys.resolve("identity.key");

        if (FileSystems.getDefault().supportedFileAttributeViews().contains("posix")) {
            assertEquals(PosixFilePermissions.fromString("rw-------"), Files.getPosixFilePermissions(file));
            return;
        }
        AclFileAttributeView view = Files.getFileAttributeView(file, AclFileAttributeView.class);
        Assumptions.assumeTrue(view != null, "no ACL support on this file system");
        UserPrincipal user = file.getFileSystem().getUserPrincipalLookupService()
                .lookupPrincipalByName(System.getProperty("user.name"));
        List<AclEntry> acl = view.getAcl();
        assertFalse(acl.isEmpty());
        for (AclEntry entry : acl) {
            assertEquals(user, entry.principal());
        }
    }

    @Test
    void concurrentFirstUseProducesOneKey() throws Exception {
        NoiseNxSuite suite = new NoiseNxSuite();
        Path keys = directory.resolve("keys");
        int workers = 4;
        ExecutorService pool = Executors.newFixedThreadPool(workers);
        CountDownLatch start = new CountDownLatch(1);
        java.util.List<Future<StaticKey>> results = new java.util.ArrayList<>();
        for (int i = 0; i < workers; i++) {
            results.add(pool.submit(() -> {
                start.await();
                return new StaticKeyStore(keys).identityFor(suite);
            }));
        }
        start.countDown();
        StaticKey first = results.get(0).get();
        for (Future<StaticKey> result : results) {
            assertArrayEquals(first.privateKey(), result.get().privateKey());
        }
        pool.shutdown();
    }
}
