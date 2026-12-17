package com.cnmimic.shell;

import net.minecraft.class_1268;
import net.minecraft.class_1269;
import net.minecraft.class_1271;
import net.minecraft.class_1657;
import net.minecraft.class_1799;
import net.minecraft.class_1836;
import net.minecraft.class_1838;
import net.minecraft.class_1937;
import net.minecraft.class_2338;
import net.minecraft.class_2561;
import net.minecraft.class_2680;
import net.minecraft.class_3222;
import net.minecraft.class_332;
import net.minecraft.class_437;
import net.minecraft.class_4587;
import net.minecraft.class_4597;
import net.minecraft.class_811;
import net.minecraft.server.MinecraftServer;

import java.util.List;

public interface MimicHotEngine {
    void onHotLoaded(String reason);
    void onHotUnloading();
    void reloadTexturesFromDisk();
    void onServerTick(MinecraftServer server);
    void onClientTick();
    void forceCleanupOnDisable(MinecraftServer server);

    int executeCommand(class_3222 sender, MinecraftServer server, String sub, String arg);

    class_1269 onFloorMicUse(class_2680 state, class_1937 world, class_2338 pos, class_1657 player, class_1268 hand);
    void onFloorMicBreak(class_1937 world, class_2338 pos, class_2680 state, class_1657 player);

    class_1271<class_1799> onRemoteUse(class_1937 world, class_1657 player, class_1268 hand);
    class_1269 onRemoteUseOnBlock(class_1838 ctx);
    void appendRemoteTooltip(class_1799 stack, class_1937 world, List<class_2561> tooltip, class_1836 ctx);

    void onServerReceiveAction(class_3222 player, String action, String payload);
    void onClientReceiveAction(String action, String payload);
    void onClientReceiveAudioChunk(String soundKey, int chunkIndex, int totalChunks, byte[] data);

    void renderFloorMicBlock(FloorMicBlockEntity entity, float tickDelta, class_4587 matrices, class_4597 consumers, int light, int overlay);
    boolean renderMimicItem3D(class_1799 stack, class_811 mode, boolean leftHanded, class_4587 matrices, class_4597 consumers, int light);
    void renderHudOverlay(class_332 ctx, float tickDelta);

    class_437 createConfigScreen(class_437 parent);
}
