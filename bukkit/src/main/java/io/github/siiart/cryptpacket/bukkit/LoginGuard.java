package io.github.siiart.cryptpacket.bukkit;

import io.github.siiart.cryptpacket.server.LoginNegotiation;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.AsyncPlayerPreLoginEvent;

/**
 * Refuses every login when encryption is (or may be) required but cannot be offered: the plugin could not start,
 * or the connections could not be intercepted.
 */
final class LoginGuard implements Listener {

    @EventHandler(priority = EventPriority.LOWEST)
    public void onPreLogin(AsyncPlayerPreLoginEvent event) {
        event.disallow(AsyncPlayerPreLoginEvent.Result.KICK_OTHER, LoginNegotiation.FAILED_MESSAGE
                + " (the server could not enable CryptPacket)");
    }
}
