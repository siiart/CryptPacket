package io.github.siiart.cryptpacket.fabric;

import java.util.List;

/** A server list entry's data, with the key fingerprints its last ping claimed; null when it claimed none. */
public interface PingMarked {

    List<String> cryptpacket$keys();

    void cryptpacket$keys(List<String> keys);
}
