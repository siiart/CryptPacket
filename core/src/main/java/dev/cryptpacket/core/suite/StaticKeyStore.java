package dev.cryptpacket.core.suite;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Persists one identity key per suite as {@code <suite-id>.key} in a directory. */
public final class StaticKeyStore implements IdentityProvider {

    private static final String PRIVATE_PREFIX = "private=";
    private static final String PUBLIC_PREFIX = "public=";

    private final Path directory;
    private final Map<String, StaticKey> cache = new ConcurrentHashMap<>();

    public StaticKeyStore(Path directory) {
        this.directory = directory;
    }

    @Override
    public StaticKey identityFor(HandshakeSuite suite) {
        return cache.computeIfAbsent(suite.id(), id -> loadOrCreate(suite));
    }

    private StaticKey loadOrCreate(HandshakeSuite suite) {
        Path file = directory.resolve(suite.id() + ".key");
        try {
            if (Files.exists(file)) {
                return read(file);
            }
            Files.createDirectories(directory);
            StaticKey key = suite.generateIdentity();
            write(file, key);
            return key;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static StaticKey read(Path file) throws IOException {
        List<String> lines = Files.readAllLines(file);
        if (lines.size() < 2
                || !lines.get(0).startsWith(PRIVATE_PREFIX)
                || !lines.get(1).startsWith(PUBLIC_PREFIX)) {
            throw new IllegalStateException("malformed key file: " + file);
        }
        Base64.Decoder decoder = Base64.getDecoder();
        return new StaticKey(
                decoder.decode(lines.get(0).substring(PRIVATE_PREFIX.length())),
                decoder.decode(lines.get(1).substring(PUBLIC_PREFIX.length())));
    }

    private static void write(Path file, StaticKey key) throws IOException {
        Base64.Encoder encoder = Base64.getEncoder();
        String text = PRIVATE_PREFIX + encoder.encodeToString(key.privateKey()) + "\n"
                + PUBLIC_PREFIX + encoder.encodeToString(key.publicKey()) + "\n";
        Path temp = file.resolveSibling(file.getFileName() + ".tmp");
        Files.deleteIfExists(temp);
        if (FileSystems.getDefault().supportedFileAttributeViews().contains("posix")) {
            Files.createFile(temp, PosixFilePermissions.asFileAttribute(
                    PosixFilePermissions.fromString("rw-------")));
        }
        Files.writeString(temp, text);
        try {
            Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
        }
    }
}
