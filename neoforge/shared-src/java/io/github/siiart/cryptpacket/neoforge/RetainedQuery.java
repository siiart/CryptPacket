package io.github.siiart.cryptpacket.neoforge;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.login.custom.CustomQueryPayload;

/**
 * A login query of CryptPacket with its bytes kept: the game itself reads and drops the bytes of unknown queries.
 *
 * <p>The payload is a proxy of the game's interface. Its method {@code id()} returns the game's class for a name
 * (ResourceLocation, or Identifier from Minecraft 1.21.11), so no class of this mod can implement it for every
 * release; the proxy hands back the object the game passed in, and this mod never names that class.
 */
public final class RetainedQuery {

    private final String id;
    private final byte[] data;

    private RetainedQuery(String id, byte[] data) {
        this.id = id;
        this.data = data;
    }

    /** The name as {@code namespace:path}. */
    public String id() {
        return id;
    }

    public byte[] data() {
        return data;
    }

    /** The payload for a query read from the network; {@code name} is the game's object for its name. */
    public static CustomQueryPayload payload(Object name, byte[] data) {
        return (CustomQueryPayload) Proxy.newProxyInstance(CustomQueryPayload.class.getClassLoader(),
                new Class<?>[] {CustomQueryPayload.class}, new Handler(name, new RetainedQuery(name.toString(), data)));
    }

    /** The query kept in a payload, or null for any other payload. */
    public static RetainedQuery of(Object payload) {
        if (payload != null && Proxy.isProxyClass(payload.getClass())
                && Proxy.getInvocationHandler(payload) instanceof Handler handler) {
            return handler.query;
        }
        return null;
    }

    private record Handler(Object name, RetainedQuery query) implements InvocationHandler {
        @Override
        public Object invoke(Object proxy, java.lang.reflect.Method method, Object[] args) {
            return switch (method.getName()) {
                case "id" -> name;
                case "write" -> {
                    ((FriendlyByteBuf) args[0]).writeBytes(query.data);
                    yield null;
                }
                case "hashCode" -> System.identityHashCode(proxy);
                case "equals" -> proxy == args[0];
                default -> "RetainedQuery[" + query.id + "]";
            };
        }
    }
}
