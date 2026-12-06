package io.github.siiart.cryptpacket.bukkit;

import java.util.Map;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;

/** {@code /cryptpacket}: prints the identity algorithms, the offered suites and their key fingerprints. */
final class InfoCommand implements CommandExecutor {

    private final Map<String, String> fingerprints;
    private final String identity;
    private final boolean requireEncryption;
    private final boolean intercepting;

    InfoCommand(Map<String, String> fingerprints, String identity, boolean requireEncryption,
            boolean intercepting) {
        this.fingerprints = fingerprints;
        this.identity = identity;
        this.requireEncryption = requireEncryption;
        this.intercepting = intercepting;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        sender.sendMessage("CryptPacket: identity = " + identity + ", require-encryption = " + requireEncryption
                + (intercepting ? "" : " (NOT active: could not hook the server's connections)"));
        fingerprints.forEach((suite, fingerprint) -> sender.sendMessage(suite + "  " + fingerprint));
        return true;
    }
}
