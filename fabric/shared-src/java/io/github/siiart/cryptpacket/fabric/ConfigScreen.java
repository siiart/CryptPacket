package io.github.siiart.cryptpacket.fabric;

import io.github.siiart.cryptpacket.fabric.common.ClientConfig;
import io.github.siiart.cryptpacket.fabric.common.ClientConfig.KeyExchange;
import io.github.siiart.cryptpacket.fabric.common.ClientRuntime;
import java.io.IOException;
import java.util.EnumMap;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.StringWidget;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The settings screen: the switch and the key exchanges, saved to {@code cryptpacket.json} on leaving.
 * Built from widgets alone, because how a screen draws itself differs between the Minecraft versions one jar serves.
 */
final class ConfigScreen extends Screen {

    private static final Logger LOG = LoggerFactory.getLogger("cryptpacket");
    private static final int WIDTH = 260;
    private static final int HEIGHT = 20;
    private static final int SPACING = 24;

    private final Screen parent;
    private final ClientRuntime runtime;
    private ClientConfig edited;
    private boolean saveFailed;
    private Button encryption;
    private final Map<KeyExchange, Button> exchanges = new EnumMap<>(KeyExchange.class);

    ConfigScreen(Screen parent, ClientRuntime runtime) {
        super(Component.translatable("cryptpacket.options.title"));
        this.parent = parent;
        this.runtime = runtime;
        this.edited = runtime.config();
    }

    @Override
    protected void init() {
        exchanges.clear();
        label(title, 12);
        if (runtime.configError().isPresent()) {
            label(Component.translatable("cryptpacket.options.unreadable"), 70);
            label(Component.translatable("cryptpacket.options.unreadable_fix"), 84);
            done(120);
            return;
        }
        int y = 32;
        encryption = addButton(y, pressed -> toggleEncryption());
        y += SPACING + 6;
        for (KeyExchange exchange : KeyExchange.values()) {
            // Partly on (a file edited by hand) switches fully on first.
            exchanges.put(exchange, addButton(y, pressed -> {
                edited = edited.with(exchange, !edited.allowsAll(exchange));
                refresh();
            }));
            y += SPACING;
        }
        label(Component.translatable(saveFailed ? "cryptpacket.options.save_failed"
                : "cryptpacket.options.order_note"), y + 2);
        done(y + 16);
        refresh();
    }

    private Button addButton(int y, Button.OnPress press) {
        return addRenderableWidget(Button.builder(Component.empty(), press)
                .bounds(width / 2 - WIDTH / 2, y, WIDTH, HEIGHT).build());
    }

    private void label(Component text, int y) {
        int textWidth = font.width(text);
        addRenderableWidget(new StringWidget(width / 2 - textWidth / 2, y, textWidth, font.lineHeight, text, font));
    }

    private void done(int y) {
        addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, pressed -> onClose())
                .bounds(width / 2 - 100, y, 200, HEIGHT).build());
    }

    private void refresh() {
        encryption.setMessage(CommonComponents.optionStatus(
                Component.translatable("cryptpacket.options.encryption"), edited.enabled()));
        exchanges.forEach((exchange, button) -> {
            // The one servers use unless their owner chose otherwise is marked.
            Component name = exchange == KeyExchange.HYBRID
                    ? Component.translatable("cryptpacket.options.standard", exchange.label())
                    : Component.literal(exchange.label());
            boolean partly = edited.allows(exchange) && !edited.allowsAll(exchange);
            button.setMessage(partly ? Component.translatable("cryptpacket.options.partly", name)
                    : CommonComponents.optionStatus(name, edited.allows(exchange)));
            button.active = !edited.allowsAll(exchange) || edited.canSwitchOff(exchange);
        });
    }

    // Turning it off also drops the protection of pinned servers, so it asks first.
    private void toggleEncryption() {
        if (!edited.enabled()) {
            edited = edited.withEnabled(true);
            refresh();
            return;
        }
        Minecraft client = Minecraft.getInstance();
        McCompat.showScreen(client, new ConfirmScreen(accepted -> {
            if (accepted) {
                edited = edited.withEnabled(false);
            }
            McCompat.showScreen(client, this);
        }, Component.translatable("cryptpacket.options.off_title"),
                Component.translatable("cryptpacket.options.off_message")));
    }

    @Override
    public void onClose() {
        // After a failed save the second attempt to leave discards the change instead of trapping the player.
        if (!saveFailed && !edited.equals(runtime.config())) {
            try {
                runtime.update(edited);
                LOG.info("event=settings_saved enabled={} suites={}", edited.enabled(), edited.suites());
            } catch (IOException e) {
                LOG.error("event=settings_not_saved", e);
                saveFailed = true;
                McCompat.showScreen(Minecraft.getInstance(), failedCopy());
                return;
            }
        }
        McCompat.showScreen(Minecraft.getInstance(), parent);
    }

    // A fresh instance so that the screen is laid out again with the error line.
    private ConfigScreen failedCopy() {
        ConfigScreen copy = new ConfigScreen(parent, runtime);
        copy.edited = edited;
        copy.saveFailed = true;
        return copy;
    }
}
