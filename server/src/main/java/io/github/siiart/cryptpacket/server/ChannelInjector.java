package io.github.siiart.cryptpacket.server;

import io.netty.channel.Channel;
import io.netty.channel.ChannelFuture;
import io.netty.channel.ChannelHandler.Sharable;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.channel.ChannelInitializer;
import java.lang.reflect.Field;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.util.AbstractList;
import java.util.ArrayList;
import java.util.List;
import java.util.RandomAccess;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

/**
 * Puts a {@link LoginInterceptor} first in every connection a server channel accepts.
 *
 * <p>A handler at the head of the listening channel sees each accepted child channel before the server's own
 * initializer does; it queues an initializer of its own that runs first and installs the interceptor. Servers
 * create their listening channels after plugins are enabled, so {@link #hook} also swaps the server's list of
 * listening channels for one that injects whatever is added later.
 */
public final class ChannelInjector implements AutoCloseable {

    public static final String ACCEPT_HANDLER_NAME = "cryptpacket-accept";

    private final Function<Channel, LoginInterceptor> interceptors;
    private final AcceptHandler acceptHandler = new AcceptHandler();
    private final Set<Channel> injected = ConcurrentHashMap.newKeySet();
    private final List<Runnable> restorers = new ArrayList<>();

    /** {@code interceptors} creates the interceptor for one accepted connection. */
    public ChannelInjector(Function<Channel, LoginInterceptor> interceptors) {
        this.interceptors = interceptors;
    }

    /** Intercepts every connection {@code serverChannel} accepts from now on. */
    public void inject(Channel serverChannel) {
        if (serverChannel.pipeline().get(ACCEPT_HANDLER_NAME) == null) {
            serverChannel.pipeline().addFirst(ACCEPT_HANDLER_NAME, acceptHandler);
        }
        injected.add(serverChannel);
    }

    /**
     * Replaces the list in {@code owner.field} by one that injects each channel put into it, and injects the
     * channels already in it. {@code toChannel} extracts the listening channel from an element.
     */
    @SuppressWarnings("unchecked")
    public <E> void hook(Object owner, Field field, Function<E, Channel> toChannel)
            throws ReflectiveOperationException {
        field.setAccessible(true);
        Object current = field.get(owner);
        if (current instanceof InjectingList<?>) {
            return;
        }
        if (!(current instanceof java.util.Collection<?> collection)) {
            throw new NoSuchFieldException(field + " is not a collection");
        }
        List<E> snapshot;
        synchronized (collection) {
            snapshot = new ArrayList<>((java.util.Collection<E>) collection);
        }
        InjectingList<E> wrapper = new InjectingList<>(snapshot, toChannel);
        field.set(owner, wrapper);
        if (field.get(owner) != wrapper) {
            throw new IllegalStateException("could not replace " + field);
        }
        restorers.add(() -> {
            try {
                if (field.get(owner) == wrapper) {
                    // The wrapper holds a copy, so what the server added or removed meanwhile is carried back first.
                    wrapper.copyInto((java.util.Collection<E>) collection);
                    field.set(owner, current);
                }
            } catch (ReflectiveOperationException ignored) {
                // the wrapper keeps working, it only stops injecting after close()
            }
        });
        for (E element : snapshot) {
            inject(toChannel.apply(element));
        }
    }

    /**
     * Hooks the list of listening channels that {@code holder} (the server's connection listener) keeps; see
     * {@link #hook}. The list is found by its type, {@code List<ChannelFuture>}, because the server's classes are
     * obfuscated or renamed between versions.
     */
    public void hookListeningChannels(Object holder) throws ReflectiveOperationException {
        Field channels = findChannelList(holder.getClass());
        if (channels == null) {
            throw new NoSuchFieldException("no List<ChannelFuture> found in " + holder.getClass().getName());
        }
        this.<ChannelFuture>hook(holder, channels, ChannelFuture::channel);
    }

    /** The field of {@code holder} (or a superclass) that is a {@code List<ChannelFuture>}, or null. */
    public static Field findChannelList(Class<?> holder) {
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

    /** Channels that currently have the accept handler. */
    public int injectedChannels() {
        return injected.size();
    }

    /** Stops intercepting new connections; connections already negotiating finish on their own. */
    @Override
    public void close() {
        for (Runnable restorer : restorers) {
            restorer.run();
        }
        restorers.clear();
        for (Channel channel : injected) {
            try {
                if (channel.pipeline().get(ACCEPT_HANDLER_NAME) != null) {
                    channel.pipeline().remove(ACCEPT_HANDLER_NAME);
                }
            } catch (RuntimeException ignored) {
                // the channel is already closed
            }
        }
        injected.clear();
    }

    @Sharable
    private final class AcceptHandler extends ChannelInboundHandlerAdapter {
        @Override
        public void channelRead(ChannelHandlerContext ctx, Object msg) {
            if (msg instanceof Channel child) {
                child.pipeline().addLast(new ChannelInitializer<Channel>() {
                    @Override
                    protected void initChannel(Channel channel) {
                        channel.pipeline().addFirst(LoginInterceptor.NAME, interceptors.apply(channel));
                    }
                });
            }
            ctx.fireChannelRead(msg);
        }
    }

    /** Writes through to a copy of the original elements and injects each channel added later. */
    private final class InjectingList<E> extends AbstractList<E> implements RandomAccess {
        private final List<E> elements;
        private final Function<E, Channel> toChannel;

        InjectingList(List<E> elements, Function<E, Channel> toChannel) {
            this.elements = elements;
            this.toChannel = toChannel;
        }

        /** Makes {@code target} hold what this list holds, touching only the elements that differ. */
        synchronized void copyInto(java.util.Collection<E> target) {
            synchronized (target) {
                target.retainAll(elements);
                for (E element : elements) {
                    if (!target.contains(element)) {
                        target.add(element);
                    }
                }
            }
        }

        @Override
        public synchronized E get(int index) {
            return elements.get(index);
        }

        @Override
        public synchronized int size() {
            return elements.size();
        }

        @Override
        public synchronized void add(int index, E element) {
            inject(toChannel.apply(element));
            elements.add(index, element);
            modCount++;
        }

        @Override
        public synchronized E set(int index, E element) {
            inject(toChannel.apply(element));
            return elements.set(index, element);
        }

        @Override
        public synchronized E remove(int index) {
            modCount++;
            return elements.remove(index);
        }
    }
}
