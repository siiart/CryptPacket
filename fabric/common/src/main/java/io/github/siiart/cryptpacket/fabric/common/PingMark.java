package io.github.siiart.cryptpacket.fabric.common;

import java.util.List;

/**
 * What the server list says about a server. Neither mark is a guarantee: anyone can copy a fingerprint into a ping
 * response. The server's key is checked when the player joins.
 */
public enum PingMark {
    /** The ping carried no mark, or CryptPacket is turned off. */
    NONE,
    /** The server says it supports CryptPacket. */
    UNVERIFIED,
    /** It also names a key that is saved for this address. */
    VERIFIED;

    /** {@code keys} is what {@link StatusReader} found for {@code address}, as typed; null when there was no mark. */
    public static PingMark of(ClientRuntime runtime, String address, List<String> keys) {
        if (keys == null || !runtime.config().enabled()) {
            return NONE;
        }
        try {
            String id = ServerId.normalize(address);
            return keys.stream().anyMatch(key -> runtime.trust().trustsKey(id, key)) ? VERIFIED : UNVERIFIED;
        } catch (RuntimeException e) {
            return UNVERIFIED; // an address or a trust file that cannot be read verifies nothing
        }
    }
}
