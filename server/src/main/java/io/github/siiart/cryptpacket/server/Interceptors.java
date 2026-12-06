package io.github.siiart.cryptpacket.server;

import io.netty.channel.Channel;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.logging.Level;
import java.util.logging.Logger;

/** Builds the per-connection interceptors. */
public final class Interceptors {

    private Interceptors() {
    }

    /** For the platforms that log through {@code java.util.logging}. */
    public static Function<Channel, LoginInterceptor> factory(CryptPacketServer state, Logger logger) {
        return factory(state, (level, message) -> logger.log(level, message));
    }

    /** {@code log} receives the level and the finished message of each connection's outcome. */
    public static Function<Channel, LoginInterceptor> factory(CryptPacketServer state,
            BiConsumer<Level, String> log) {
        boolean require = state.config().requireEncryption();
        List<String> statusKeys = state.advertisedKeys();
        return channel -> new LoginInterceptor(state::newNegotiator, require, (outcome, detail) -> {
            String peer = LoginInterceptor.peer(channel);
            switch (outcome) {
                case UPGRADED -> log.accept(Level.FINE, "[" + peer + "] connection encrypted");
                case VANILLA -> log.accept(Level.FINE, "[" + peer + "] not encrypted: " + detail);
                case REJECTED -> log.accept(Level.WARNING, "[" + peer + "] rejected: " + detail);
            }
        }, statusKeys);
    }
}
