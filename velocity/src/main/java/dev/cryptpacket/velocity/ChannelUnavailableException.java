package dev.cryptpacket.velocity;

/** The Netty channel of a login connection could not be reached. */
public final class ChannelUnavailableException extends Exception {

    public ChannelUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
