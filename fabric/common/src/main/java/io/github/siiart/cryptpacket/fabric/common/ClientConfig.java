package io.github.siiart.cryptpacket.fabric.common;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.siiart.cryptpacket.core.suite.NoiseNxSuite;
import io.github.siiart.cryptpacket.core.suite.SuiteIds;
import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Client settings.
 *
 * @param suites suite ids the client accepts; their order does not matter, the server's does
 * @param trustOnFirstUse pin an unknown server key automatically
 * @param enabled false to behave as if the mod were not installed
 */
public record ClientConfig(List<String> suites, boolean trustOnFirstUse, boolean enabled) {

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    /** What the settings screen switches, in the order it lists them: one key exchange with all its ciphers. */
    public enum KeyExchange {
        HYBRID("X25519+ML-KEM-768", NoiseNxSuite.HYBRID_ID, NoiseNxSuite.HYBRID_AES_GCM_ID),
        X25519("X25519", NoiseNxSuite.DEFAULT_ID, NoiseNxSuite.AES_GCM_ID),
        HYBRID_1024("X25519+ML-KEM-1024", NoiseNxSuite.HYBRID_1024_ID, NoiseNxSuite.HYBRID_1024_AES_GCM_ID);

        private final String label;
        private final List<String> suites;

        KeyExchange(String label, String... suites) {
            this.label = label;
            this.suites = List.of(suites);
        }

        public String label() {
            return label;
        }
    }

    public ClientConfig {
        suites = List.copyOf(suites);
    }

    public static ClientConfig defaults() {
        return new ClientConfig(known(), true, true);
    }

    private static List<String> known() {
        return Arrays.stream(KeyExchange.values()).flatMap(exchange -> exchange.suites.stream()).toList();
    }

    public static ClientConfig load(Path file) throws IOException {
        String text;
        try {
            text = Files.readString(file);
        } catch (NoSuchFileException missing) {
            return defaults();
        }
        try {
            JsonObject root = JsonParser.parseString(text).getAsJsonObject();
            List<String> suites = defaults().suites();
            if (root.has("suites")) {
                suites = new ArrayList<>();
                for (JsonElement element : root.getAsJsonArray("suites")) {
                    String id = element.getAsString();
                    if (!SuiteIds.isValid(id)) {
                        throw new IllegalStateException("invalid suite id: " + id);
                    }
                    suites.add(id);
                }
                if (suites.isEmpty()) {
                    throw new IllegalStateException("suites must not be empty");
                }
            }
            return new ClientConfig(suites, flag(root, "trustOnFirstUse"), flag(root, "enabled"));
        } catch (RuntimeException e) {
            throw new IOException("invalid " + file + ": " + e.getMessage(), e);
        }
    }

    // Both switches are on unless the file says otherwise.
    private static boolean flag(JsonObject root, String name) {
        if (!root.has(name)) {
            return true;
        }
        var primitive = root.getAsJsonPrimitive(name);
        if (!primitive.isBoolean()) {
            throw new IllegalStateException(name + " must be true or false");
        }
        return primitive.getAsBoolean();
    }

    /** Writes the settings, keeping entries of an existing file that this version does not know. */
    public void save(Path file) throws IOException {
        JsonObject root;
        try {
            root = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
        } catch (NoSuchFileException missing) {
            root = new JsonObject();
        } catch (RuntimeException e) {
            throw new IOException("invalid " + file + ": " + e.getMessage(), e);
        }
        root.addProperty("enabled", enabled);
        root.addProperty("trustOnFirstUse", trustOnFirstUse);
        JsonArray array = new JsonArray();
        suites.forEach(array::add);
        root.add("suites", array);

        Path directory = file.toAbsolutePath().getParent();
        Files.createDirectories(directory);
        Path temp = Files.createTempFile(directory, "cryptpacket", ".tmp");
        try {
            Files.writeString(temp, GSON.toJson(root) + "\n");
            try {
                Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    public ClientConfig withEnabled(boolean value) {
        return new ClientConfig(suites, trustOnFirstUse, value);
    }

    /** True when at least one cipher of the key exchange is accepted. */
    public boolean allows(KeyExchange exchange) {
        return exchange.suites.stream().anyMatch(suites::contains);
    }

    /** False when a file edited by hand accepts only some of its ciphers. */
    public boolean allowsAll(KeyExchange exchange) {
        return suites.containsAll(exchange.suites);
    }

    /** False for the only key exchange that is still on: a client with none could connect to no server. */
    public boolean canSwitchOff(KeyExchange exchange) {
        return Arrays.stream(KeyExchange.values()).anyMatch(other -> other != exchange && allows(other));
    }

    /** Switches every cipher of a key exchange; unknown ids in the list are kept. */
    public ClientConfig with(KeyExchange exchange, boolean on) {
        if (!on && !canSwitchOff(exchange)) {
            return this;
        }
        List<String> known = known();
        List<String> next = new ArrayList<>(known.stream()
                .filter(id -> exchange.suites.contains(id) ? on : suites.contains(id))
                .toList());
        suites.stream().filter(id -> !known.contains(id)).forEach(next::add);
        return new ClientConfig(next, trustOnFirstUse, enabled);
    }
}
