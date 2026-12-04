package io.github.siiart.cryptpacket.fabric;

import com.terraformersmc.modmenu.api.ConfigScreenFactory;
import com.terraformersmc.modmenu.api.ModMenuApi;

/** Opens the settings from Mod Menu. Only Mod Menu loads this class, so the mod does not depend on it. */
public final class ModMenuIntegration implements ModMenuApi {

    @Override
    public ConfigScreenFactory<?> getModConfigScreenFactory() {
        return parent -> new ConfigScreen(parent, CryptPacketClient.runtime());
    }
}
