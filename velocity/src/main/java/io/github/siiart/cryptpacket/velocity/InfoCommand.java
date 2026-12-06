package io.github.siiart.cryptpacket.velocity;

import com.velocitypowered.api.command.SimpleCommand;
import java.util.Map;
import net.kyori.adventure.text.Component;

/** {@code /cryptpacket}: prints the identity algorithms, the offered suites and their key fingerprints. */
final class InfoCommand implements SimpleCommand {

    static final String PERMISSION = "cryptpacket.admin";

    private final Map<String, String> fingerprints;
    private final String identity;
    private final boolean requireEncryption;

    InfoCommand(Map<String, String> fingerprints, String identity, boolean requireEncryption) {
        this.fingerprints = fingerprints;
        this.identity = identity;
        this.requireEncryption = requireEncryption;
    }

    @Override
    public void execute(Invocation invocation) {
        invocation.source().sendMessage(Component.text("CryptPacket: identity = " + identity + ", require-encryption = " + requireEncryption));
        fingerprints.forEach((suite, fingerprint) ->
                invocation.source().sendMessage(Component.text(suite + "  " + fingerprint)));
    }

    @Override
    public boolean hasPermission(Invocation invocation) {
        return invocation.source().hasPermission(PERMISSION);
    }
}
