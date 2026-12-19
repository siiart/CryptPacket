package io.github.siiart.cryptpacket.fabric.common;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.List;

/**
 * Whether the F3 screen is open. From 1.21.9 the game also draws the debug screen while it is closed, for the entries
 * set to "always", so drawing no longer means that it is open. The 1.21.x module compiles against a version without
 * these members, so they are looked up by name; they have other names at run time depending on the loader.
 */
public final class DebugScreenState {

    private final Field entries;
    private final Method shown;

    private DebugScreenState(Field entries, Method shown) {
        this.entries = entries;
        this.shown = shown;
    }

    /**
     * @param client the game's class
     * @param fieldNames the names the field with the debug entries may have
     * @param methodNames the names the entries' "is the screen open" method may have
     */
    public static DebugScreenState of(Class<?> client, List<String> fieldNames, List<String> methodNames) {
        for (String fieldName : fieldNames) {
            Field field;
            try {
                field = client.getField(fieldName);
            } catch (NoSuchFieldException e) {
                continue;
            }
            for (String methodName : methodNames) {
                try {
                    return new DebugScreenState(field, field.getType().getMethod(methodName));
                } catch (NoSuchMethodException e) {
                    // the next name
                }
            }
        }
        return new DebugScreenState(null, null);
    }

    /** True too when the game offers no way to ask: up to 1.21.8 it only draws the screen while it is open. */
    public boolean isOpen(Object client) {
        if (shown == null) {
            return true;
        }
        try {
            return (Boolean) shown.invoke(entries.get(client));
        } catch (IllegalAccessException | InvocationTargetException e) {
            return true;
        }
    }
}
