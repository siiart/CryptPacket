package io.github.siiart.cryptpacket.fabric.common;

import io.netty.channel.Channel;
import io.netty.util.AttributeKey;
import java.util.Optional;

/**
 * The player's permission to join a pinned server that stopped encrypting. It is bound to a single connection when
 * that connection is opened; only a join that succeeds with it is remembered (see {@link PlaintextChoices}). The pin
 * itself is not touched.
 */
public final class PlaintextPermit {

    private static final AttributeKey<Boolean> ALLOWED = AttributeKey.valueOf("cryptpacket.plaintextAllowed");

    private String offered;
    private String granted;

    /** A connection to this server was refused for not encrypting; the disconnect screen may offer to allow it. */
    public synchronized void offer(String serverId) {
        offered = serverId;
    }

    /** The offer of the refusal being shown. It is handed out once, so a later disconnect screen cannot show it. */
    public synchronized Optional<String> takeOffer() {
        Optional<String> taken = Optional.ofNullable(offered);
        offered = null;
        return taken;
    }

    /** The player confirmed: the next connection, if it goes to this server, may stay unencrypted. */
    public synchronized void grant(String serverId) {
        granted = serverId;
    }

    /** Withdraws a grant whose connection never started. */
    public synchronized void revoke() {
        granted = null;
    }

    /** Called when a connection is opened. Whatever server it goes to, it uses up the grant. */
    public synchronized void begin(String serverId, Channel channel) {
        channel.attr(ALLOWED).set(serverId.equals(granted));
        granted = null;
        offered = null;
    }

    public static boolean allows(Channel channel) {
        return Boolean.TRUE.equals(channel.attr(ALLOWED).get());
    }
}
