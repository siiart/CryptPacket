package io.github.siiart.cryptpacket.core.suite;

import java.util.regex.Pattern;

/** Syntax of suite wire ids. */
public final class SuiteIds {

    public static final Pattern PATTERN = Pattern.compile("[a-z0-9][a-z0-9._+-]{0,63}");

    private SuiteIds() {
    }

    public static boolean isValid(String id) {
        return id != null && PATTERN.matcher(id).matches();
    }

    /** Returns the id, or throws {@link IllegalArgumentException} when it is malformed. */
    public static String require(String id) {
        if (!isValid(id)) {
            throw new IllegalArgumentException("invalid suite id: " + id);
        }
        return id;
    }
}