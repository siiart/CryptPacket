package io.github.siiart.cryptpacket.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.siiart.cryptpacket.core.identity.IdentityKeys;
import io.github.siiart.cryptpacket.core.identity.IdentityAlgorithm;
import io.github.siiart.cryptpacket.core.negotiation.ServerNegotiator;
import io.github.siiart.cryptpacket.core.suite.NoiseNxSuite;
import io.github.siiart.cryptpacket.core.suite.StaticKey;
import io.github.siiart.cryptpacket.core.suite.SuiteRegistry;
import io.netty.channel.ChannelFuture;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.channel.embedded.EmbeddedChannel;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ChannelInjectorTest {

    /** Shaped like the server's connection listener: a private final list of listening channels. */
    private static final class Holder {
        private final List<ChannelFuture> channels = Collections.synchronizedList(new ArrayList<>());
    }

    private ChannelInjector injector;
    private final List<EmbeddedChannel> opened = new ArrayList<>();

    @BeforeEach
    void setUp() {
        SuiteRegistry registry = SuiteRegistry.defaults();
        StaticKey identity = IdentityKeys.generate(IdentityAlgorithm.DEFAULT);
        ServerNegotiator negotiator = new ServerNegotiator(registry, List.of(NoiseNxSuite.DEFAULT_ID), s -> identity);
        injector = new ChannelInjector(channel ->
                new LoginInterceptor(() -> negotiator, false, (outcome, detail) -> { }));
    }

    @AfterEach
    void tearDown() {
        injector.close();
        opened.forEach(EmbeddedChannel::finishAndReleaseAll);
    }

    private EmbeddedChannel open(io.netty.channel.ChannelHandler... handlers) {
        EmbeddedChannel channel = new EmbeddedChannel(handlers);
        opened.add(channel);
        return channel;
    }

    /** What the server's acceptor does: hands a new child channel to the listening channel's pipeline. */
    private EmbeddedChannel accept(EmbeddedChannel server) {
        EmbeddedChannel child = open(new ChannelInboundHandlerAdapter());
        server.pipeline().fireChannelRead(child);
        return child;
    }

    @Test
    void putsTheInterceptorFirstInAcceptedConnections() {
        EmbeddedChannel server = open();
        injector.inject(server);
        EmbeddedChannel child = accept(server);
        assertEquals(LoginInterceptor.class, child.pipeline().first().getClass());
        assertNotNull(child.pipeline().get(LoginInterceptor.NAME));
    }

    @Test
    void leavesConnectionsAloneBeforeInjection() {
        EmbeddedChannel server = open();
        EmbeddedChannel child = accept(server);
        assertNull(child.pipeline().get(LoginInterceptor.NAME));
    }

    @Test
    void injectingTwiceAddsOneHandler() {
        EmbeddedChannel server = open();
        injector.inject(server);
        injector.inject(server);
        EmbeddedChannel child = accept(server);
        assertEquals(1, child.pipeline().names().stream().filter(LoginInterceptor.NAME::equals).count());
    }

    @Test
    void closeStopsInterceptingNewConnections() {
        EmbeddedChannel server = open();
        injector.inject(server);
        injector.close();
        assertNull(accept(server).pipeline().get(LoginInterceptor.NAME));
    }

    @Test
    void hookInjectsChannelsAlreadyListedAndThoseAddedLater() throws Exception {
        Holder holder = new Holder();
        EmbeddedChannel early = open();
        holder.channels.add(early.newSucceededFuture());
        Field field = Holder.class.getDeclaredField("channels");

        injector.<ChannelFuture>hook(holder, field, ChannelFuture::channel);
        assertNotNull(accept(early).pipeline().get(LoginInterceptor.NAME));

        EmbeddedChannel late = open();
        holder.channels.add(late.newSucceededFuture());
        assertNotNull(accept(late).pipeline().get(LoginInterceptor.NAME));
        assertEquals(2, holder.channels.size());
        assertEquals(2, injector.injectedChannels());
    }

    @Test
    void hookingTwiceKeepsOneWrapper() throws Exception {
        Holder holder = new Holder();
        Field field = Holder.class.getDeclaredField("channels");
        injector.<ChannelFuture>hook(holder, field, ChannelFuture::channel);
        Object first = holder.channels;
        injector.<ChannelFuture>hook(holder, field, ChannelFuture::channel);
        assertSame(first, holder.channels);
    }

    @Test
    void closeRestoresTheOriginalList() throws Exception {
        Holder holder = new Holder();
        List<ChannelFuture> original = holder.channels;
        Field field = Holder.class.getDeclaredField("channels");
        injector.<ChannelFuture>hook(holder, field, ChannelFuture::channel);
        assertTrue(holder.channels != original);
        injector.close();
        assertSame(original, holder.channels);
    }

    @Test
    void closeKeepsChangesMadeToTheListWhileHooked() throws Exception {
        Holder holder = new Holder();
        ChannelFuture removed = open().newSucceededFuture();
        ChannelFuture kept = open().newSucceededFuture();
        holder.channels.add(removed);
        holder.channels.add(kept);
        List<ChannelFuture> original = holder.channels;
        Field field = Holder.class.getDeclaredField("channels");
        injector.<ChannelFuture>hook(holder, field, ChannelFuture::channel);

        ChannelFuture added = open().newSucceededFuture();
        holder.channels.add(added);
        holder.channels.remove(removed);
        injector.close();

        assertSame(original, holder.channels);
        assertEquals(List.of(kept, added), new ArrayList<>(holder.channels));
    }

    @Test
    void theHookedListKeepsTheServersOwnContents() throws Exception {
        Holder holder = new Holder();
        EmbeddedChannel early = open();
        ChannelFuture future = early.newSucceededFuture();
        holder.channels.add(future);
        Field field = Holder.class.getDeclaredField("channels");
        injector.<ChannelFuture>hook(holder, field, ChannelFuture::channel);
        assertEquals(List.of(future), new ArrayList<>(holder.channels));
        holder.channels.remove(future);
        assertTrue(holder.channels.isEmpty());
    }

    /** A holder with no list of channels. */
    private static final class NoChannels {
        private final String name = "not a list";
        private final List<String> others = new ArrayList<>();
    }

    @Test
    void hookListeningChannelsFindsTheListByItsType() throws Exception {
        Holder holder = new Holder();
        EmbeddedChannel early = open();
        holder.channels.add(early.newSucceededFuture());

        injector.hookListeningChannels(holder);
        assertNotNull(accept(early).pipeline().get(LoginInterceptor.NAME));

        EmbeddedChannel late = open();
        holder.channels.add(late.newSucceededFuture());
        assertNotNull(accept(late).pipeline().get(LoginInterceptor.NAME));
    }

    @Test
    void hookListeningChannelsFailsWhenThereIsNoListOfChannels() {
        assertNull(ChannelInjector.findChannelList(NoChannels.class));
        assertThrows(NoSuchFieldException.class, () -> injector.hookListeningChannels(new NoChannels()));
    }
}
