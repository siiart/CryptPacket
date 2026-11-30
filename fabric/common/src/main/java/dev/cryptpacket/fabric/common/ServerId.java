package dev.cryptpacket.fabric.common;

import java.util.Locale;

/** Normalizes the address a player typed into a stable server identity used for key pinning. */
public final class ServerId {

    private static final int DEFAULT_PORT = 25565;

    private ServerId() {
    }

    public static String normalize(String address) {
        String value = address == null ? "" : address.trim().toLowerCase(Locale.ROOT);
        String host = value;
        int port = DEFAULT_PORT;
        if (value.startsWith("[")) {
            int end = value.indexOf(']');
            if (end < 0) {
                throw new IllegalArgumentException("invalid address: " + address);
            }
            host = value.substring(0, end + 1);
            String rest = value.substring(end + 1);
            if (!rest.isEmpty()) {
                if (!rest.startsWith(":")) {
                    throw new IllegalArgumentException("invalid address: " + address);
                }
                port = parsePort(rest.substring(1), address);
            }
        } else {
            int colon = value.lastIndexOf(':');
            if (colon >= 0 && value.indexOf(':') == colon) {
                host = value.substring(0, colon);
                port = parsePort(value.substring(colon + 1), address);
            }
        }
        while (host.endsWith(".")) {
            host = host.substring(0, host.length() - 1);
        }
        if (host.isEmpty()) {
            throw new IllegalArgumentException("invalid address: " + address);
        }
        return host + ":" + port;
    }

    private static int parsePort(String text, String address) {
        try {
            int port = Integer.parseInt(text);
            if (port < 1 || port > 65535) {
                throw new IllegalArgumentException("invalid port in address: " + address);
            }
            return port;
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("invalid port in address: " + address, e);
        }
    }
}
