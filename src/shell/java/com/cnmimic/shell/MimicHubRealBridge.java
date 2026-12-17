package com.cnmimic.shell;

import com.cnhub.api.CnHubApi;
import net.minecraft.class_1799;
import net.minecraft.class_310;
import net.minecraft.server.MinecraftServer;

import java.util.List;
import java.util.function.Supplier;

final class MimicHubRealBridge {
    private MimicHubRealBridge() {}

    static boolean isEnabled(String modId) { return CnHubApi.isEnabled(modId); }

    static void setEnabled(String modId, boolean enabled, MinecraftServer server, boolean broadcast) {
        CnHubApi.setEnabled(modId, enabled, server, broadcast);
    }

    static void registerMain(Supplier<List<class_1799>> items) {
        CnHubApi.registerCreativeItems(MimicBridge.MOD_ID, MimicBridge.DISPLAY_NAME, 90, items);
        CnHubApi.registerMod(new CnHubApi.ModDescriptor(
                MimicBridge.MOD_ID,
                MimicBridge.DISPLAY_NAME,
                "落地麦克风声音模仿打分 · 遥控器多麦同题",
                CnHubApi.ModCategory.GAMEPLAY,
                90,
                true,
                (enabled, server) -> {
                    if (!enabled && server != null) {
                        MimicHotEngine e = MimicBridge.getEngine();
                        if (e != null) e.forceCleanupOnDisable(server);
                    }
                }
        ));
    }

    static void registerClient() {
        CnHubApi.setClientMenuOpener(MimicBridge.MOD_ID, () -> {
            class_310 mc = class_310.method_1551();
            MimicHotEngine e = MimicBridge.getEngine();
            if (mc != null && e != null) {
                mc.method_1507(e.createConfigScreen(mc.field_1755));
            }
        });
    }
}
