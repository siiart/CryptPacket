package io.github.siiart.cryptpacket.bungee;

import java.util.Map;
import net.md_5.bungee.api.CommandSender;
import net.md_5.bungee.api.chat.TextComponent;
import net.md_5.bungee.api.plugin.Command;

/** {@code /cryptpacket}: prints the identity algorithms, the offered suites and their key fingerprints. */
final class InfoCommand extends Command {

    private final Map<String, String> fingerprints;
    private final String identity;
    private final boolean requireEncryption;
    private final boolean intercepting;

    InfoCommand(Map<String, String> fingerprints, String identity, boolean requireEncryption,
            boolean intercepting) {
        super("cryptpacket", "cryptpacket.admin");
        this.fingerprints = fingerprints;
        this.identity = identity;
        this.requireEncryption = requireEncryption;
        this.intercepting = intercepting;
    }

    @Override
    public void execute(CommandSender sender, String[] args) {
        sender.sendMessage(new TextComponent("CryptPacket: identity = " + identity + ", require-encryption = " + requireEncryption
                + (intercepting ? "" : " (NOT active: could not hook the proxy's connections)")));
        fingerprints.forEach((suite, fingerprint) ->
                sender.sendMessage(new TextComponent(suite + "  " + fingerprint)));
    }
}
