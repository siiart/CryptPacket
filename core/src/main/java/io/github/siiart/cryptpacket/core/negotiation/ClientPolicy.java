package io.github.siiart.cryptpacket.core.negotiation;

import io.github.siiart.cryptpacket.core.suite.NoiseNxSuite;
import java.util.List;

/**
 * Client-side acceptance rules.
 *
 * @param acceptedSuites suite ids the client is willing to use
 * @param trustOnFirstUse whether an unknown server key is pinned automatically
 */
public record ClientPolicy(List<String> acceptedSuites, boolean trustOnFirstUse) {

    public ClientPolicy {
        acceptedSuites = List.copyOf(acceptedSuites);
    }

    public static ClientPolicy defaults() {
        return new ClientPolicy(List.of(NoiseNxSuite.HYBRID_ID, NoiseNxSuite.HYBRID_AES_GCM_ID,
                NoiseNxSuite.DEFAULT_ID, NoiseNxSuite.AES_GCM_ID, NoiseNxSuite.HYBRID_1024_ID,
                NoiseNxSuite.HYBRID_1024_AES_GCM_ID), true);
    }
}
