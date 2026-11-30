package dev.cryptpacket.velocity;

/** The plugin configuration is missing or invalid. */
public final class ConfigException extends Exception {

    public ConfigException(String message) {
        super(message);
    }

    public ConfigException(String message, Throwable cause) {
        super(message, cause);
    }
}
