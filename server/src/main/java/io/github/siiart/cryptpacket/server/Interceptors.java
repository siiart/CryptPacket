package io.github.siiart.cryptpacket.server;

import io.netty.channel.Channel;
import java.util.List;
import java.util.function.Function;
import java.util.logging.Level;
import java.util.logging.Logger;

/** Builds the per-connection interceptors for the platforms that log through {@code java.util.logging}. */
public final class Interceptors {

    private Interceptors() {
    }

    public static Function<Channel, LoginInterceptor> factory(CryptPacketServer state, Logger logger) {
        boolean require = state.config().requireEncryption();
        List<String> statusKeys = state.advertisedKeys();
        return channel -> new LoginInterceptor(state::newNegotiator, require, (outcome, detail) -> {
            String peer = LoginInterceptor.peer(channel);
            switch (outcome) {
                case UPGRADED -> logger.log(Level.FINE, "[{0}] connection encrypted", peer);
                case VANILLA -> logger.log(Level.FINE, "[{0}] not encrypted: {1}", new Object[] {peer, detail});
                case REJECTED -> logger.log(Level.WARNING, "[{0}] rejected: {1}", new Object[] {peer, detail});
            }
        }, statusKeys);
    }
}
