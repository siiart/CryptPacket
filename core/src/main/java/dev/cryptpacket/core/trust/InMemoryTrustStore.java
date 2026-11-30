package dev.cryptpacket.core.trust;

import java.security.MessageDigest;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public final class InMemoryTrustStore implements TrustStore {

    private final Map<String, byte[]> pins = new ConcurrentHashMap<>();
    private final Map<String, Boolean> servers = new ConcurrentHashMap<>();

    @Override
    public TrustDecision check(String serverId, String suiteId, byte[] publicKey) {
        byte[] pinned = pins.get(pinKey(serverId, suiteId));
        if (pinned == null) {
            return TrustDecision.UNKNOWN;
        }
        return MessageDigest.isEqual(pinned, publicKey) ? TrustDecision.TRUSTED : TrustDecision.CHANGED;
    }

    @Override
    public void remember(String serverId, String suiteId, byte[] publicKey) {
        pins.put(pinKey(serverId, suiteId), publicKey.clone());
        servers.put(serverId, Boolean.TRUE);
    }

    @Override
    public boolean expectsSecure(String serverId) {
        return servers.containsKey(serverId);
    }

    private static String pinKey(String serverId, String suiteId) {
        return serverId + "\n" + suiteId;
    }
}
