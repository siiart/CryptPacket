package io.github.siiart.cryptpacket.fabric.common;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.siiart.cryptpacket.core.trust.TrustStore;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Pins stored as {@code {"version":1,"servers":{"host:port":{"suite":"SHA256:..."}}}}, plus an optional
 * {@code "plaintext":["host:port"]} list of {@link PlaintextChoices}.
 * Every operation reads the file, and every change is made under a file lock on the latest content, so several
 * clients sharing one config directory never lose each other's pins. An unreadable file blocks the store instead of
 * being treated as empty and is never overwritten.
 */
public final class FileTrustStore implements TrustStore, PlaintextChoices {

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Object PROCESS_LOCK = new Object();

    /** The parsed file with the timestamp and size it had when it was read. */
    private record Snapshot(FileTime modified, long size, Content content) {
    }

    private final Path file;
    private final String blocked;
    private volatile Snapshot cached;

    private FileTrustStore(Path file, String blocked) {
        this.file = file;
        this.blocked = blocked;
    }

    public static FileTrustStore open(Path file) {
        try {
            load(file);
            return new FileTrustStore(file, null);
        } catch (IllegalStateException e) {
            return new FileTrustStore(file, e.getMessage());
        }
    }

    public Optional<String> blockedReason() {
        return Optional.ofNullable(blocked);
    }

    @Override
    public Optional<String> pinned(String serverId, String suiteId) {
        requireReadable();
        return Optional.ofNullable(current().servers().getOrDefault(serverId, Map.of()).get(suiteId));
    }

    @Override
    public boolean pinIfAbsent(String serverId, String suiteId, String fingerprint) {
        requireReadable();
        return update(content -> {
            Map<String, String> suites = content.servers().computeIfAbsent(serverId, id -> new TreeMap<>());
            if (suites.containsKey(suiteId)) {
                return false;
            }
            suites.put(suiteId, fingerprint);
            return true;
        });
    }

    @Override
    public boolean trustsKey(String serverId, String fingerprint) {
        requireReadable();
        return current().servers().getOrDefault(serverId, Map.of()).containsValue(fingerprint);
    }

    @Override
    public void replace(String serverId, String suiteId, String fingerprint) {
        requireReadable();
        update(content -> {
            Map<String, String> suites = new TreeMap<>();
            suites.put(suiteId, fingerprint);
            content.servers().put(serverId, suites);
            return true;
        });
    }

    @Override
    public boolean expectsSecure(String serverId) {
        requireReadable();
        return !current().servers().getOrDefault(serverId, Map.of()).isEmpty();
    }

    @Override
    public boolean acceptsPlaintext(String serverId) {
        requireReadable();
        return current().plaintext().contains(serverId);
    }

    @Override
    public void rememberPlaintext(String serverId) {
        requireReadable();
        update(content -> content.plaintext().add(serverId));
    }

    @Override
    public void forgetPlaintext(String serverId) {
        requireReadable();
        update(content -> content.plaintext().remove(serverId));
    }

    private record Content(Map<String, Map<String, String>> servers, Set<String> plaintext) {
    }

    private interface Change {
        boolean apply(Content content);
    }

    // Reads the latest content under the lock, applies the change, and writes only if it changed anything.
    private boolean update(Change change) {
        try {
            Files.createDirectories(file.toAbsolutePath().getParent());
            synchronized (PROCESS_LOCK) {
                try (FileChannel channel = FileChannel.open(file.resolveSibling(file.getFileName() + ".lock"),
                        StandardOpenOption.CREATE, StandardOpenOption.WRITE);
                        FileLock ignored = channel.lock()) {
                    Content content = load(file);
                    boolean changed = change.apply(content);
                    if (changed) {
                        persist(content);
                        cached = null;
                    }
                    return changed;
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    // The file is parsed again only when its timestamp or size differ from the last read, so a change made by
    // another client sharing the file is still seen on the next call. Changes are always made on a fresh load().
    private Content current() {
        try {
            BasicFileAttributes attributes = Files.readAttributes(file, BasicFileAttributes.class);
            Snapshot snapshot = cached;
            if (snapshot != null && snapshot.modified().equals(attributes.lastModifiedTime())
                    && snapshot.size() == attributes.size()) {
                return snapshot.content();
            }
            Content content = load(file);
            cached = new Snapshot(attributes.lastModifiedTime(), attributes.size(), content);
            return content;
        } catch (IOException e) {
            // A missing file reads as empty and an unreadable one fails closed, both inside load().
            cached = null;
            return load(file);
        }
    }

    private void requireReadable() {
        if (blocked != null) {
            throw new IllegalStateException(blocked);
        }
    }

    private static Content load(Path file) {
        Content content = new Content(new TreeMap<>(), new TreeSet<>());
        try {
            parse(Files.readString(file), content);
        } catch (NoSuchFileException missing) {
            return content;
        } catch (IOException | RuntimeException e) {
            throw new IllegalStateException("cannot read " + file + ": " + e.getMessage(), e);
        }
        return content;
    }

    private static void parse(String text, Content target) {
        JsonObject root = JsonParser.parseString(text).getAsJsonObject();
        if (root.get("version") == null || root.get("version").getAsInt() != 1) {
            throw new IllegalStateException("unsupported trust file version");
        }
        for (Map.Entry<String, JsonElement> server : root.getAsJsonObject("servers").entrySet()) {
            String id = ServerId.upgrade(server.getKey());
            boolean current = id.equals(server.getKey());
            Map<String, String> suites = target.servers().computeIfAbsent(id, key -> new TreeMap<>());
            for (Map.Entry<String, JsonElement> suite : server.getValue().getAsJsonObject().entrySet()) {
                if (!suite.getValue().isJsonPrimitive() || !suite.getValue().getAsJsonPrimitive().isString()) {
                    throw new IllegalStateException("fingerprint must be a string");
                }
                // Where both forms of an id were saved, the current one wins.
                if (current) {
                    suites.put(suite.getKey(), suite.getValue().getAsString());
                } else {
                    suites.putIfAbsent(suite.getKey(), suite.getValue().getAsString());
                }
            }
        }
        if (root.has("plaintext")) {
            for (JsonElement server : root.getAsJsonArray("plaintext")) {
                if (!server.isJsonPrimitive() || !server.getAsJsonPrimitive().isString()) {
                    throw new IllegalStateException("server must be a string");
                }
                target.plaintext().add(ServerId.upgrade(server.getAsString()));
            }
        }
    }

    private void persist(Content content) throws IOException {
        JsonObject root = new JsonObject();
        root.addProperty("version", 1);
        JsonObject serversJson = new JsonObject();
        for (Map.Entry<String, Map<String, String>> server : content.servers().entrySet()) {
            JsonObject suitesJson = new JsonObject();
            server.getValue().forEach(suitesJson::addProperty);
            serversJson.add(server.getKey(), suitesJson);
        }
        root.add("servers", serversJson);
        if (!content.plaintext().isEmpty()) {
            JsonArray plaintextJson = new JsonArray();
            content.plaintext().forEach(plaintextJson::add);
            root.add("plaintext", plaintextJson);
        }

        Path temp = file.resolveSibling(file.getFileName() + ".tmp");
        Files.writeString(temp, GSON.toJson(root) + "\n");
        try {
            Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
        }
    }
}
