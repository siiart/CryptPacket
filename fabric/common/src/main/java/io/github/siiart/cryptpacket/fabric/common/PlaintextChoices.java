package io.github.siiart.cryptpacket.fabric.common;

/**
 * Pinned servers the player joined without encryption and does not want to be asked about again. The choice lasts
 * until the server offers encryption again.
 */
public interface PlaintextChoices {

    boolean acceptsPlaintext(String serverId);

    void rememberPlaintext(String serverId);

    void forgetPlaintext(String serverId);
}
