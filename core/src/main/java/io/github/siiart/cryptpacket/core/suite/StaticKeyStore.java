package io.github.siiart.cryptpacket.core.suite;

import io.github.siiart.cryptpacket.core.identity.IdentityAlgorithm;
import io.github.siiart.cryptpacket.core.identity.IdentityKeys;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclEntryPermission;
import java.nio.file.attribute.AclEntryType;
import java.nio.file.attribute.AclFileAttributeView;
import java.nio.file.attribute.PosixFilePermissions;
import java.nio.file.attribute.UserPrincipal;
import java.util.Base64;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.logging.Logger;

/**
 * Persists the server identity as {@code identity.key} in a directory, shared by all suites. A missing file is
 * created with the algorithms this store was given; a file that holds other algorithms is used as it is, with a
 * warning, and never replaced, because the fingerprint, and with it every client's pin, would change.
 */
public final class StaticKeyStore implements IdentityProvider {

    private static final String PRIVATE_PREFIX = "private=";
    private static final Object PROCESS_LOCK = new Object();

    private final Path directory;
    private final List<IdentityAlgorithm> algorithms;
    private final Consumer<String> warnings;
    private final Map<String, StaticKey> cache = new ConcurrentHashMap<>();

    /** A store that creates ML-DSA-65 identities. */
    public StaticKeyStore(Path directory) {
        this(directory, IdentityAlgorithm.DEFAULT);
    }

    /** Warnings go to the {@code CryptPacket} logger of {@code java.util.logging}. */
    public StaticKeyStore(Path directory, List<IdentityAlgorithm> algorithms) {
        this(directory, algorithms, message -> Logger.getLogger("CryptPacket").warning(message));
    }

    /**
     * {@code algorithms} are what a new identity is made of. They are not applied to a file that exists: its
     * identity is used as it is, because replacing it would change the fingerprint every client has pinned, and
     * refusing to start would leave the server without encryption. {@code warnings} receives a message when the
     * file holds other algorithms.
     */
    public StaticKeyStore(Path directory, List<IdentityAlgorithm> algorithms, Consumer<String> warnings) {
        this.directory = directory;
        this.algorithms = List.copyOf(algorithms);
        this.warnings = warnings;
    }

    @Override
    public StaticKey identityFor(HandshakeSuite suite) {
        return cache.computeIfAbsent(suite.identityType(), type -> loadOrCreate(suite));
    }

    private StaticKey loadOrCreate(HandshakeSuite suite) {
        Path file = directory.resolve(suite.identityType() + ".key");
        try {
            Files.createDirectories(directory);
            synchronized (PROCESS_LOCK) {
                try (FileChannel channel = FileChannel.open(directory.resolve(".lock"),
                        StandardOpenOption.CREATE, StandardOpenOption.WRITE);
                        FileLock ignored = channel.lock()) {
                    try {
                        StaticKey key = read(file, suite);
                        List<IdentityAlgorithm> stored = IdentityKeys.algorithms(key.privateKey());
                        if (!stored.equals(sorted(algorithms))) {
                            warnings.accept(file + " holds a " + IdentityAlgorithm.describe(stored)
                                    + " identity but the configuration asks for "
                                    + IdentityAlgorithm.describe(sorted(algorithms)) + ". The file is kept and used,"
                                    + " so the configured identity is ignored. Delete the file to switch to the"
                                    + " configured identity (clients will be asked to trust the new key).");
                        }
                        return key;
                    } catch (NoSuchFileException missing) {
                        StaticKey key = IdentityKeys.generate(algorithms);
                        write(file, key);
                        return key;
                    }
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static List<IdentityAlgorithm> sorted(List<IdentityAlgorithm> algorithms) {
        return algorithms.stream().sorted(java.util.Comparator.comparingInt(IdentityAlgorithm::id)).toList();
    }

    private static StaticKey read(Path file, HandshakeSuite suite) throws IOException {
        List<String> lines = Files.readAllLines(file);
        String line = lines.stream().filter(l -> l.startsWith(PRIVATE_PREFIX)).findFirst()
                .orElseThrow(() -> new IllegalStateException("malformed key file: " + file));
        try {
            return suite.identityFromPrivate(Base64.getDecoder().decode(line.substring(PRIVATE_PREFIX.length())));
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException("malformed key file: " + file, e);
        }
    }

    // Windows: replace the inherited ACL with a single entry for the current user. No ACL support means no ACL to widen.
    private static void restrictToCurrentUser(Path file) throws IOException {
        AclFileAttributeView view = Files.getFileAttributeView(file, AclFileAttributeView.class);
        if (view == null) {
            return;
        }
        UserPrincipal user;
        try {
            user = file.getFileSystem().getUserPrincipalLookupService()
                    .lookupPrincipalByName(System.getProperty("user.name"));
        } catch (IOException e) {
            user = view.getOwner();
        }
        view.setAcl(List.of(AclEntry.newBuilder()
                .setType(AclEntryType.ALLOW)
                .setPrincipal(user)
                .setPermissions(EnumSet.allOf(AclEntryPermission.class))
                .build()));
    }

    private static void write(Path file, StaticKey key) throws IOException {
        String text = PRIVATE_PREFIX + Base64.getEncoder().encodeToString(key.privateKey()) + "\n";
        Path temp = file.resolveSibling(file.getFileName() + ".tmp");
        Files.deleteIfExists(temp);
        if (FileSystems.getDefault().supportedFileAttributeViews().contains("posix")) {
            Files.createFile(temp, PosixFilePermissions.asFileAttribute(
                    PosixFilePermissions.fromString("rw-------")));
        } else {
            Files.createFile(temp);
            restrictToCurrentUser(temp);
        }
        Files.writeString(temp, text);
        try {
            Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
        }
    }
}
