package com.cnmimic.shell;

import net.minecraft.class_1792;
import net.minecraft.class_2248;
import net.minecraft.class_2591;
import net.minecraft.class_2960;

public final class MimicBridge {
    public static final String MOD_ID = "cnmimic";
    public static final String DISPLAY_NAME = "模仿派对";

    public static final class_2960 C2S_ACTION = new class_2960(MOD_ID, "c2s_action");
    public static final class_2960 S2C_ACTION = new class_2960(MOD_ID, "s2c_action");
    public static final class_2960 S2C_AUDIO_CHUNK = new class_2960(MOD_ID, "s2c_audio_chunk");
    public static final class_2960 S2C_HOT_RELOAD = new class_2960(MOD_ID, "s2c_hot_reload");

    public static class_2248 BLOCK_FLOOR_MIC;
    public static class_1792 ITEM_FLOOR_MIC;
    public static class_1792 ITEM_MIC_REMOTE;
    public static class_2591<FloorMicBlockEntity> BE_FLOOR_MIC;

    private static volatile MimicHotEngine engine;

    private MimicBridge() {}

    public static MimicHotEngine getEngine() { return engine; }
    public static void setEngine(MimicHotEngine next) { engine = next; }
}
