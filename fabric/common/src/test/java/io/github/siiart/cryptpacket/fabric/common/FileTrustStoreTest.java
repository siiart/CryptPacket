package io.github.siiart.cryptpacket.fabric.common;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class FileTrustStoreTest {

    @Test
    void trustsAKeyPinnedUnderAnySuiteUntilAChangeIsApproved(@org.junit.jupiter.api.io.TempDir Path temp) {
        FileTrustStore store = FileTrustStore.open(temp.resolve("trust.json"));
        store.pinIfAbsent("a:25565", "suite-one", "SHA256:old");
        store.pinIfAbsent("a:25565", "suite-two", "SHA256:old");

        assertEquals(true, store.trustsKey("a:25565", "SHA256:old"));
        assertEquals(false, store.trustsKey("b:25565", "SHA256:old"));

        store.replace("a:25565", "suite-two", "SHA256:new");

        assertEquals(false, store.trustsKey("a:25565", "SHA256:old"));
        assertEquals(Optional.empty(), store.pinned("a:25565", "suite-one"));
        assertEquals(Optional.of("SHA256:new"), store.pinned("a:25565", "suite-two"));
    }

    @TempDir
    Path directory;

    /** Earlier versions saved a bare IPv6 address without brackets. */
    @Test
    void keepsWhatWasSavedForAnIpv6ServerWithoutBrackets() throws IOException {
        Path file = directory.resolve("trust.json");
        Files.writeString(file, "{\"version\":1,\"servers\":{\"2001:db8::1:25565\":{\"suite\":\"SHA256:old\"}},"
                + "\"plaintext\":[\"::1:25565\"]}");
        FileTrustStore store = FileTrustStore.open(file);

        assertEquals(Optional.of("SHA256:old"), store.pinned("[2001:db8::1]:25565", "suite"));
        assertTrue(store.acceptsPlaintext("[::1]:25565"));

        store.pinIfAbsent("a:25565", "suite", "SHA256:one");
        String saved = Files.readString(file);
        assertTrue(saved.contains("\"[2001:db8::1]:25565\"") && saved.contains("\"[::1]:25565\""), saved);
        assertFalse(saved.contains("\"2001:db8::1:25565\""), saved);
    }

    @Test
    void theBracketedEntryWinsOverTheOneSavedWithoutBrackets() throws IOException {
        for (boolean oldFirst : new boolean[] {true, false}) {
            String old = "\"::1:25565\":{\"one\":\"SHA256:old\",\"two\":\"SHA256:kept\"}";
            String current = "\"[::1]:25565\":{\"one\":\"SHA256:new\"}";
            Path file = directory.resolve("trust-" + oldFirst + ".json");
            Files.writeString(file, "{\"version\":1,\"servers\":{"
                    + (oldFirst ? old + "," + current : current + "," + old) + "}}");
            FileTrustStore store = FileTrustStore.open(file);

            assertEquals(Optional.of("SHA256:new"), store.pinned("[::1]:25565", "one"));
            assertEquals(Optional.of("SHA256:kept"), store.pinned("[::1]:25565", "two"));
        }
    }

    @Test
    void startsEmptyWhenTheFileIsMissing() {
        FileTrustStore store = FileTrustStore.open(directory.resolve("trust.json"));
        assertEquals(Optional.empty(), store.pinned("a:25565", "suite"));
        assertFalse(store.expectsSecure("a:25565"));
        assertTrue(store.blockedReason().isEmpty());
    }

    @Test
    void pinsSurviveReopening() {
        Path file = directory.resolve("nested").resolve("trust.json");
        FileTrustStore first = FileTrustStore.open(file);
        assertTrue(first.pinIfAbsent("a:25565", "suite", "SHA256:one"));

        FileTrustStore second = FileTrustStore.open(file);
        assertEquals(Optional.of("SHA256:one"), second.pinned("a:25565", "suite"));
        assertTrue(second.expectsSecure("a:25565"));
        assertFalse(second.expectsSecure("b:25565"));
    }

    @Test
    void pinIfAbsentNeverOverwritesAndReplaceDoes() {
        Path file = directory.resolve("trust.json");
        FileTrustStore store = FileTrustStore.open(file);
        assertTrue(store.pinIfAbsent("a:25565", "suite", "SHA256:one"));
        assertFalse(store.pinIfAbsent("a:25565", "suite", "SHA256:two"));
        assertEquals(Optional.of("SHA256:one"), store.pinned("a:25565", "suite"));

        store.replace("a:25565", "suite", "SHA256:two");
        assertEquals(Optional.of("SHA256:two"), FileTrustStore.open(file).pinned("a:25565", "suite"));
    }

    @Test
    void thePlaintextChoiceSurvivesReopeningAndLaterPins() {
        Path file = directory.resolve("trust.json");
        FileTrustStore store = FileTrustStore.open(file);
        store.pinIfAbsent("a:25565", "suite", "SHA256:a");
        store.rememberPlaintext("a:25565");
        store.pinIfAbsent("b:25565", "suite", "SHA256:b");

        FileTrustStore reopened = FileTrustStore.open(file);
        assertTrue(reopened.acceptsPlaintext("a:25565"));
        assertFalse(reopened.acceptsPlaintext("b:25565"));

        reopened.forgetPlaintext("a:25565");
        assertFalse(store.acceptsPlaintext("a:25565"));
        assertEquals(Optional.of("SHA256:a"), store.pinned("a:25565", "suite"));
    }

    @Test
    void aWrongPlaintextListBlocks() throws IOException {
        Path file = directory.resolve("trust.json");
        Files.writeString(file, "{\"version\":1,\"servers\":{},\"plaintext\":[5]}");
        assertTrue(FileTrustStore.open(file).blockedReason().isPresent());
    }

    @Test
    void aMalformedFileBlocksAndIsNeverOverwritten() throws IOException {
        Path file = directory.resolve("trust.json");
        Files.writeString(file, "{ not json");

        FileTrustStore store = FileTrustStore.open(file);

        assertTrue(store.blockedReason().isPresent());
        assertThrows(IllegalStateException.class, () -> store.pinned("a:25565", "suite"));
        assertThrows(IllegalStateException.class, () -> store.pinIfAbsent("a:25565", "suite", "SHA256:x"));
        assertThrows(IllegalStateException.class, () -> store.expectsSecure("a:25565"));
        assertEquals("{ not json", Files.readString(file));
    }

    @Test
    void aWrongStructureBlocks() throws IOException {
        Path file = directory.resolve("trust.json");
        Files.writeString(file, "{\"version\":2,\"servers\":{}}");
        assertTrue(FileTrustStore.open(file).blockedReason().isPresent());

        Files.writeString(file, "{\"version\":1,\"servers\":{\"a:25565\":{\"suite\":5}}}");
        assertTrue(FileTrustStore.open(file).blockedReason().isPresent());
    }

    @Test
    void instancesSharingAFileSeeAndKeepEachOthersPins() {
        Path file = directory.resolve("trust.json");
        FileTrustStore first = FileTrustStore.open(file);
        FileTrustStore second = FileTrustStore.open(file);

        assertTrue(first.pinIfAbsent("a:25565", "suite", "SHA256:a"));
        assertTrue(second.pinIfAbsent("b:25565", "suite", "SHA256:b"));

        assertEquals(Optional.of("SHA256:a"), second.pinned("a:25565", "suite"));
        assertTrue(second.expectsSecure("a:25565"));
        FileTrustStore reopened = FileTrustStore.open(file);
        assertEquals(Optional.of("SHA256:a"), reopened.pinned("a:25565", "suite"));
        assertEquals(Optional.of("SHA256:b"), reopened.pinned("b:25565", "suite"));
        assertFalse(second.pinIfAbsent("a:25565", "suite", "SHA256:other"));
    }

    @Test
    void aFileBrokenAfterOpeningFailsClosedAndIsNotOverwritten() throws IOException {
        Path file = directory.resolve("trust.json");
        FileTrustStore store = FileTrustStore.open(file);
        assertTrue(store.pinIfAbsent("a:25565", "suite", "SHA256:a"));

        Files.writeString(file, "{ not json");

        assertThrows(IllegalStateException.class, () -> store.expectsSecure("a:25565"));
        assertThrows(IllegalStateException.class, () -> store.pinIfAbsent("b:25565", "suite", "SHA256:b"));
        assertThrows(IllegalStateException.class, () -> store.replace("a:25565", "suite", "SHA256:c"));
        assertEquals("{ not json", Files.readString(file));
    }

    @Test
    void aFileRewrittenByAnotherProgramIsSeenEvenWhenTheSizeIsTheSame() throws IOException {
        Path file = directory.resolve("trust.json");
        FileTrustStore store = FileTrustStore.open(file);
        store.pinIfAbsent("a:25565", "suite", "SHA256:aaaa");
        assertEquals(Optional.of("SHA256:aaaa"), store.pinned("a:25565", "suite"));

        String rewritten = Files.readString(file).replace("SHA256:aaaa", "SHA256:bbbb");
        Files.writeString(file, rewritten);
        Files.setLastModifiedTime(file, java.nio.file.attribute.FileTime.fromMillis(
                Files.getLastModifiedTime(file).toMillis() + 5_000));

        assertEquals(Optional.of("SHA256:bbbb"), store.pinned("a:25565", "suite"));
    }

    @Test
    void aDeletedFileReadsAsEmptyAfterBeingCached() throws IOException {
        Path file = directory.resolve("trust.json");
        FileTrustStore store = FileTrustStore.open(file);
        store.pinIfAbsent("a:25565", "suite", "SHA256:a");
        assertTrue(store.expectsSecure("a:25565"));

        Files.delete(file);

        assertFalse(store.expectsSecure("a:25565"));
    }

    @Test
    void concurrentPinningStoresExactlyOneFingerprint() throws Exception {
        Path file = directory.resolve("trust.json");
        FileTrustStore store = FileTrustStore.open(file);
        AtomicInteger stored = new AtomicInteger();
        Thread[] threads = new Thread[8];
        for (int i = 0; i < threads.length; i++) {
            String fingerprint = "SHA256:" + i;
            threads[i] = new Thread(() -> {
                if (store.pinIfAbsent("a:25565", "suite", fingerprint)) {
                    stored.incrementAndGet();
                }
            });
            threads[i].start();
        }
        for (Thread thread : threads) {
            thread.join();
        }
        assertEquals(1, stored.get());
        assertEquals(store.pinned("a:25565", "suite"), FileTrustStore.open(file).pinned("a:25565", "suite"));
    }
}
