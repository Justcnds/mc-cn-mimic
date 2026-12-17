package com.cnmimic.shell;

import com.terraformersmc.modmenu.api.ConfigScreenFactory;
import com.terraformersmc.modmenu.api.ModMenuApi;

public final class MimicModMenuIntegration implements ModMenuApi {
    @Override
    public ConfigScreenFactory<?> getModConfigScreenFactory() {
        return parent -> {
            MimicHotEngine e = MimicBridge.getEngine();
            return (e != null) ? e.createConfigScreen(parent) : null;
        };
    }
}
