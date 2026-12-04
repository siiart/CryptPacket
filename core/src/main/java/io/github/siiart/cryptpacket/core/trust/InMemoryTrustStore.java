package io.github.siiart.cryptpacket.core.trust;

import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

public final class InMemoryTrustStore implements TrustStore {

    private final Map<String, String> pins = new ConcurrentHashMap<>();
    private final Set<String> servers = ConcurrentHashMap.newKeySet();

    @Override
    public Optional<String> pinned(String serverId, String suiteId) {
        return Optional.ofNullable(pins.get(pinKey(serverId, suiteId)));
    }

    @Override
    public boolean pinIfAbsent(String serverId, String suiteId, String fingerprint) {
        boolean stored = pins.putIfAbsent(pinKey(serverId, suiteId), fingerprint) == null;
        if (stored) {
            servers.add(serverId);
        }
        return stored;
    }

    @Override
    public boolean trustsKey(String serverId, String fingerprint) {
        return pins.entrySet().stream()
                .anyMatch(pin -> pin.getKey().startsWith(serverId + "\n") && pin.getValue().equals(fingerprint));
    }

    @Override
    public void replace(String serverId, String suiteId, String fingerprint) {
        pins.keySet().removeIf(key -> key.startsWith(serverId + "\n"));
        pins.put(pinKey(serverId, suiteId), fingerprint);
        servers.add(serverId);
    }

    @Override
    public boolean expectsSecure(String serverId) {
        return servers.contains(serverId);
    }

    private static String pinKey(String serverId, String suiteId) {
        return serverId + "\n" + suiteId;
    }
}
