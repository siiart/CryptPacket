package io.github.siiart.cryptpacket.bukkit;

import io.github.siiart.cryptpacket.server.ChannelInjector;
import io.netty.channel.ChannelFuture;
import java.lang.reflect.Field;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.util.List;
import org.bukkit.Bukkit;

/**
 * Finds the list of listening channels inside the server and hands it to a {@link ChannelInjector}.
 * The server's classes are obfuscated or renamed between versions, so the list is found by its type
 * ({@code List<ChannelFuture>}) instead of by name.
 */
final class ServerChannels {

    private ServerChannels() {
    }

    /** Start the server with {@code -Dcryptpacket.simulateHookFailure=true} to exercise the failure path. */
    static final String SIMULATE_FAILURE_PROPERTY = "cryptpacket.simulateHookFailure";

    static void hook(ChannelInjector injector) throws ReflectiveOperationException {
        if (Boolean.getBoolean(SIMULATE_FAILURE_PROPERTY)) {
            throw new NoSuchFieldException("simulated by -D" + SIMULATE_FAILURE_PROPERTY);
        }
        Object craftServer = Bukkit.getServer();
        Object minecraftServer = craftServer.getClass().getMethod("getServer").invoke(craftServer);
        for (Class<?> type = minecraftServer.getClass(); type != null; type = type.getSuperclass()) {
            for (Field field : type.getDeclaredFields()) {
                if (field.getType().isPrimitive() || java.lang.reflect.Modifier.isStatic(field.getModifiers())) {
                    continue;
                }
                Object holder = valueOf(field, minecraftServer);
                if (holder == null || !holder.getClass().getName().startsWith("net.minecraft.")) {
                    continue;
                }
                Field channels = findChannelList(holder.getClass());
                if (channels != null) {
                    injector.<ChannelFuture>hook(holder, channels, ChannelFuture::channel);
                    return;
                }
            }
        }
        throw new NoSuchFieldException("no List<ChannelFuture> found in " + minecraftServer.getClass().getName());
    }

    private static Object valueOf(Field field, Object owner) {
        try {
            field.setAccessible(true);
            return field.get(owner);
        } catch (ReflectiveOperationException | RuntimeException e) {
            return null;
        }
    }

    private static Field findChannelList(Class<?> holder) {
        for (Class<?> type = holder; type != null && type != Object.class; type = type.getSuperclass()) {
            for (Field field : type.getDeclaredFields()) {
                if (List.class.isAssignableFrom(field.getType()) && isListOfChannelFutures(field.getGenericType())) {
                    return field;
                }
            }
        }
        return null;
    }

    private static boolean isListOfChannelFutures(Type type) {
        return type instanceof ParameterizedType parameterized
                && parameterized.getActualTypeArguments().length == 1
                && parameterized.getActualTypeArguments()[0] == ChannelFuture.class;
    }
}
