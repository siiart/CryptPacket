package io.github.siiart.cryptpacket.fabric.common;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.siiart.cryptpacket.core.suite.NoiseNxSuite;
import io.github.siiart.cryptpacket.core.suite.SuiteIds;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Client settings.
 *
 * @param suites suite ids the client accepts
 * @param trustOnFirstUse pin an unknown server key automatically
 */
public record ClientConfig(List<String> suites, boolean trustOnFirstUse) {

    public ClientConfig {
        suites = List.copyOf(suites);
    }

    public static ClientConfig defaults() {
        return new ClientConfig(List.of(NoiseNxSuite.HYBRID_ID, NoiseNxSuite.HYBRID_AES_GCM_ID,
                NoiseNxSuite.DEFAULT_ID, NoiseNxSuite.AES_GCM_ID), true);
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
            boolean tofu = true;
            if (root.has("trustOnFirstUse")) {
                var primitive = root.getAsJsonPrimitive("trustOnFirstUse");
                if (!primitive.isBoolean()) {
                    throw new IllegalStateException("trustOnFirstUse must be true or false");
                }
                tofu = primitive.getAsBoolean();
            }
            return new ClientConfig(suites, tofu);
        } catch (RuntimeException e) {
            throw new IOException("invalid " + file + ": " + e.getMessage(), e);
        }
    }
}
