package io.github.siiart.cryptpacket.fabric.harness;

import io.github.siiart.cryptpacket.fabric.CryptPacketClient;
import io.github.siiart.cryptpacket.fabric.McCompat;
import io.github.siiart.cryptpacket.fabric.PingMarked;
import io.github.siiart.cryptpacket.fabric.common.PingMark;
import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen;
import net.minecraft.client.gui.screens.multiplayer.ServerSelectionList;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.ServerList;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * With {@code -Dcryptpacket.pingTest=true}: shows the server list with the server joined before, the same one under
 * an address it was never joined by and a server without the plugin, and takes screenshots of the ping bars and
 * their tooltips. Join {@code localhost:25565} with the same config directory first, so that its key is saved.
 * {@code cryptpacket.pingServer} (default: the {@code autoconnect} address) names another address for that server and
 * {@code cryptpacket.pingPlain} the one without the plugin.
 */
public final class PingTest {

    private static final Logger LOG = LoggerFactory.getLogger("cryptpacket-harness");
    private static int ticks;
    private static final String JOINED = System.getProperty("cryptpacket.pingServer",
            System.getProperty("cryptpacket.autoconnect", "localhost:25565"));
    private static final String PLAIN = System.getProperty("cryptpacket.pingPlain", "localhost:25567");

    private PingTest() {
    }

    public static void install(Consumer<Consumer<Minecraft>> ticker) {
        ticker.accept(client -> {
            if (HarnessCompat.currentScreen(client) == null) {
                return;
            }
            ticks++;
            try {
                run(client);
            } catch (Exception | LinkageError e) {
                LOG.error("CRYPTPACKET_RESULT ping failed tick={}", ticks, e);
                client.stop();
            }
        });
    }

    private static void run(Minecraft client) throws Exception {
        switch (ticks) {
            case 200 -> {
                ServerList servers = new ServerList(client);
                servers.add(new ServerData("joined before", JOINED, ServerData.Type.OTHER), false);
                servers.add(new ServerData("never joined", otherName(JOINED), ServerData.Type.OTHER), false);
                servers.add(new ServerData("without plugin", PLAIN, ServerData.Type.OTHER), false);
                servers.save();
                McCompat.showScreen(client, new JoinMultiplayerScreen(new TitleScreen()));
            }
            case 500 -> {
                for (var entry : entries(client)) {
                    ServerData data = entry.getServerData();
                    List<String> keys = ((PingMarked) (Object) data).cryptpacket$keys();
                    LOG.info("CRYPTPACKET_RESULT ping server={} ping={} keys={} mark={}", data.ip, data.ping,
                            keys == null ? "none" : keys.size(),
                            PingMark.of(CryptPacketClient.runtime(), data.ip, keys));
                }
                HarnessCompat.screenshot(client, "ping-1-list.png");
            }
            case 510, 530 -> hover(client, 0);
            case 560 -> HarnessCompat.screenshot(client, "ping-2-joined.png");
            case 570, 590 -> hover(client, 1);
            case 620 -> HarnessCompat.screenshot(client, "ping-3-never-joined.png");
            case 630, 650 -> hover(client, 2);
            case 680 -> HarnessCompat.screenshot(client, "ping-4-without-plugin.png");
            case 740 -> {
                LOG.info("CRYPTPACKET_RESULT ping done");
                client.stop();
            }
            default -> {
            }
        }
    }

    // The same server under an address it was never joined by.
    private static String otherName(String address) {
        return address.replaceFirst("^localhost", "127.0.0.1");
    }

    private static ServerSelectionList list(Minecraft client) {
        for (var child : HarnessCompat.currentScreen(client).children()) {
            if (child instanceof ServerSelectionList list) {
                return list;
            }
        }
        throw new IllegalStateException("no server list");
    }

    private static List<ServerSelectionList.OnlineServerEntry> entries(Minecraft client) {
        return list(client).children().stream()
                .filter(ServerSelectionList.OnlineServerEntry.class::isInstance)
                .map(ServerSelectionList.OnlineServerEntry.class::cast)
                .toList();
    }

    private static void hover(Minecraft client, int index) throws ReflectiveOperationException {
        int[] icon = HarnessCompat.pingIcon(HarnessCompat.currentScreen(client), entries(client).get(index), index);
        var window = client.getWindow();
        // The cursor position is the first two doubles of the mouse handler, whatever the run time calls them.
        List<Field> position = Arrays.stream(client.mouseHandler.getClass().getDeclaredFields())
                .filter(field -> field.getType() == double.class)
                .limit(2)
                .toList();
        for (int axis = 0; axis < 2; axis++) {
            position.get(axis).setAccessible(true);
        }
        position.get(0).setDouble(client.mouseHandler,
                (double) icon[0] * window.getScreenWidth() / window.getGuiScaledWidth());
        position.get(1).setDouble(client.mouseHandler,
                (double) icon[1] * window.getScreenHeight() / window.getGuiScaledHeight());
    }
}
