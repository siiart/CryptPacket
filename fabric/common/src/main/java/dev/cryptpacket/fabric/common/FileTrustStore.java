package dev.cryptpacket.fabric.common;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.cryptpacket.core.trust.TrustStore;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

/**
 * Pins stored as {@code {"version":1,"servers":{"host:port":{"suite":"SHA256:..."}}}}.
 * An unreadable file blocks the store instead of being treated as empty, so existing pins are never lost.
 */
public final class FileTrustStore implements TrustStore {

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private final Path file;
    private final Map<String, Map<String, String>> servers;
    private final String blocked;

    private FileTrustStore(Path file, Map<String, Map<String, String>> servers, String blocked) {
        this.file = file;
        this.servers = servers;
        this.blocked = blocked;
    }

    public static FileTrustStore open(Path file) {
        Map<String, Map<String, String>> loaded = new TreeMap<>();
        try {
            parse(Files.readString(file), loaded);
        } catch (NoSuchFileException missing) {
            return new FileTrustStore(file, loaded, null);
        } catch (IOException | RuntimeException e) {
            return new FileTrustStore(file, new TreeMap<>(), "cannot read " + file + ": " + e.getMessage());
        }
        return new FileTrustStore(file, loaded, null);
    }

    public Optional<String> blockedReason() {
        return Optional.ofNullable(blocked);
    }

    @Override
    public synchronized Optional<String> pinned(String serverId, String suiteId) {
        requireReadable();
        return Optional.ofNullable(servers.getOrDefault(serverId, Map.of()).get(suiteId));
    }

    @Override
    public synchronized boolean pinIfAbsent(String serverId, String suiteId, String fingerprint) {
        requireReadable();
        Map<String, String> suites = servers.computeIfAbsent(serverId, id -> new TreeMap<>());
        if (suites.containsKey(suiteId)) {
            return false;
        }
        suites.put(suiteId, fingerprint);
        try {
            persist();
        } catch (IOException e) {
            suites.remove(suiteId);
            if (suites.isEmpty()) {
                servers.remove(serverId);
            }
            throw new UncheckedIOException(e);
        }
        return true;
    }

    @Override
    public synchronized void replace(String serverId, String suiteId, String fingerprint) {
        requireReadable();
        Map<String, String> suites = servers.computeIfAbsent(serverId, id -> new TreeMap<>());
        String previous = suites.put(suiteId, fingerprint);
        try {
            persist();
        } catch (IOException e) {
            if (previous == null) {
                suites.remove(suiteId);
            } else {
                suites.put(suiteId, previous);
            }
            if (suites.isEmpty()) {
                servers.remove(serverId);
            }
            throw new UncheckedIOException(e);
        }
    }

    @Override
    public synchronized boolean expectsSecure(String serverId) {
        requireReadable();
        return !servers.getOrDefault(serverId, Map.of()).isEmpty();
    }

    private void requireReadable() {
        if (blocked != null) {
            throw new IllegalStateException(blocked);
        }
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

    private void persist() throws IOException {
        JsonObject root = new JsonObject();
        root.addProperty("version", 1);
        JsonObject serversJson = new JsonObject();
        for (Map.Entry<String, Map<String, String>> server : servers.entrySet()) {
            JsonObject suitesJson = new JsonObject();
            server.getValue().forEach(suitesJson::addProperty);
            serversJson.add(server.getKey(), suitesJson);
        }
        root.add("servers", serversJson);

        Files.createDirectories(file.toAbsolutePath().getParent());
        Path temp = file.resolveSibling(file.getFileName() + ".tmp");
        Files.writeString(temp, GSON.toJson(root) + "\n");
        try {
            Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
        }
    }
}
