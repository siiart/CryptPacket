package io.github.siiart.cryptpacket.fabric.common;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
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
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

/**
 * Pins stored as {@code {"version":1,"servers":{"host:port":{"suite":"SHA256:..."}}}}.
 * Every operation reads the file, and every change is made under a file lock on the latest content, so several
 * clients sharing one config directory never lose each other's pins. An unreadable file blocks the store instead of
 * being treated as empty and is never overwritten.
 */
public final class FileTrustStore implements TrustStore {

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Object PROCESS_LOCK = new Object();

    private final Path file;
    private final String blocked;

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
        return Optional.ofNullable(load(file).getOrDefault(serverId, Map.of()).get(suiteId));
    }

    @Override
    public boolean pinIfAbsent(String serverId, String suiteId, String fingerprint) {
        requireReadable();
        return update(servers -> {
            Map<String, String> suites = servers.computeIfAbsent(serverId, id -> new TreeMap<>());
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
        return load(file).getOrDefault(serverId, Map.of()).containsValue(fingerprint);
    }

    @Override
    public void replace(String serverId, String suiteId, String fingerprint) {
        requireReadable();
        update(servers -> {
            Map<String, String> suites = new TreeMap<>();
            suites.put(suiteId, fingerprint);
            servers.put(serverId, suites);
            return true;
        });
    }

    @Override
    public boolean expectsSecure(String serverId) {
        requireReadable();
        return !load(file).getOrDefault(serverId, Map.of()).isEmpty();
    }

    private interface Change {
        boolean apply(Map<String, Map<String, String>> servers);
    }

    // Reads the latest content under the lock, applies the change, and writes only if it changed anything.
    private boolean update(Change change) {
        try {
            Files.createDirectories(file.toAbsolutePath().getParent());
            synchronized (PROCESS_LOCK) {
                try (FileChannel channel = FileChannel.open(file.resolveSibling(file.getFileName() + ".lock"),
                        StandardOpenOption.CREATE, StandardOpenOption.WRITE);
                        FileLock ignored = channel.lock()) {
                    Map<String, Map<String, String>> servers = load(file);
                    boolean changed = change.apply(servers);
                    if (changed) {
                        persist(servers);
                    }
                    return changed;
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private void requireReadable() {
        if (blocked != null) {
            throw new IllegalStateException(blocked);
        }
    }

    private static Map<String, Map<String, String>> load(Path file) {
        Map<String, Map<String, String>> servers = new TreeMap<>();
        try {
            parse(Files.readString(file), servers);
        } catch (NoSuchFileException missing) {
            return servers;
        } catch (IOException | RuntimeException e) {
            throw new IllegalStateException("cannot read " + file + ": " + e.getMessage(), e);
        }
        return servers;
    }

    private static void parse(String text, Map<String, Map<String, String>> target) {
        JsonObject root = JsonParser.parseString(text).getAsJsonObject();
        if (root.get("version") == null || root.get("version").getAsInt() != 1) {
            throw new IllegalStateException("unsupported trust file version");
        }
        for (Map.Entry<String, JsonElement> server : root.getAsJsonObject("servers").entrySet()) {
            Map<String, String> suites = new TreeMap<>();
            for (Map.Entry<String, JsonElement> suite : server.getValue().getAsJsonObject().entrySet()) {
                if (!suite.getValue().isJsonPrimitive() || !suite.getValue().getAsJsonPrimitive().isString()) {
                    throw new IllegalStateException("fingerprint must be a string");
                }
                suites.put(suite.getKey(), suite.getValue().getAsString());
            }
            target.put(server.getKey(), suites);
        }
    }

    private void persist(Map<String, Map<String, String>> servers) throws IOException {
        JsonObject root = new JsonObject();
        root.addProperty("version", 1);
        JsonObject serversJson = new JsonObject();
        for (Map.Entry<String, Map<String, String>> server : servers.entrySet()) {
            JsonObject suitesJson = new JsonObject();
            server.getValue().forEach(suitesJson::addProperty);
            serversJson.add(server.getKey(), suitesJson);
        }
        root.add("servers", serversJson);

        Path temp = file.resolveSibling(file.getFileName() + ".tmp");
        Files.writeString(temp, GSON.toJson(root) + "\n");
        try {
            Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
        }
    }
}
