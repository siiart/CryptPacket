package io.github.siiart.cryptpacket.server;

import io.netty.channel.Channel;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Consumer;

/** Answers login queries synchronously from scripted responders; a missing responder means "not understood". */
final class ScriptedTransport implements LoginTransport {

    interface Responder {
        byte[] respond(byte[] payload) throws Exception;
    }

    final EmbeddedChannel channel;
    final Map<String, Responder> responders = new HashMap<>();
    boolean channelAvailable = true;
    boolean closed;
    String disconnectReason;

    ScriptedTransport(EmbeddedChannel channel) {
        this.channel = channel;
    }

    @Override
    public void query(String name, byte[] payload, Consumer<byte[]> response) {
        Responder responder = responders.get(name);
        byte[] answer;
        try {
            answer = responder == null ? null : responder.respond(payload);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
        response.accept(answer);
    }

    @Override
    public Channel channel() throws ChannelUnavailableException {
        if (!channelAvailable) {
            throw new ChannelUnavailableException("scripted", new RuntimeException("scripted"));
        }
        return channel;
    }

    @Override
    public void disconnect(String reason) {
        closed = true;
        disconnectReason = reason;
    }
}
