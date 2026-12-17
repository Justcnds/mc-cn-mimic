package com.cnmimic.shell;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.BlockEntityRendererRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.fabricmc.fabric.api.object.builder.v1.block.entity.FabricBlockEntityTypeBuilder;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.class_1747;
import net.minecraft.class_1792;
import net.minecraft.class_1799;
import net.minecraft.class_2168;
import net.minecraft.class_2170;
import net.minecraft.class_2378;
import net.minecraft.class_2540;
import net.minecraft.class_2561;
import net.minecraft.class_2960;
import net.minecraft.class_3222;
import net.minecraft.class_4970;
import net.minecraft.class_7923;
import net.minecraft.server.MinecraftServer;

import java.io.InputStream;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;

/**
 * Static Fabric Shell for Mimic Party ("模仿派对").
 */
public class MimicShellMod implements ModInitializer, ClientModInitializer {
    private static boolean mainInit = false;
    private static boolean clientInit = false;
    private static int autoWatchTicks = 0;
    private static long lastKnownHotMtime = 0L;
    private static ChildFirstHotLoader currentLoader = null;

    @Override
    public void onInitialize() {
        if (mainInit) return;
        mainInit = true;

        MimicBridge.BLOCK_FLOOR_MIC = class_2378.method_10230(
                class_7923.field_41175,
                new class_2960(MimicBridge.MOD_ID, "floor_mic"),
                new FloorMicBlock(class_4970.class_2251.method_9637().method_9632(0.6f).method_22488())
        );
        MimicBridge.ITEM_FLOOR_MIC = class_2378.method_10230(
                class_7923.field_41178,
                new class_2960(MimicBridge.MOD_ID, "floor_mic"),
                new class_1747(MimicBridge.BLOCK_FLOOR_MIC, new class_1792.class_1793().method_7889(16))
        );
        MimicBridge.ITEM_MIC_REMOTE = class_2378.method_10230(
                class_7923.field_41178,
                new class_2960(MimicBridge.MOD_ID, "mic_remote"),
                new MicRemoteItem(new class_1792.class_1793().method_7889(1))
        );
        MimicBridge.BE_FLOOR_MIC = class_2378.method_10230(
                class_7923.field_41181,
                new class_2960(MimicBridge.MOD_ID, "floor_mic"),
                FabricBlockEntityTypeBuilder.create(FloorMicBlockEntity::new, MimicBridge.BLOCK_FLOOR_MIC).build()
        );

        MimicHubCompat.registerMain(() -> List.of(
                new class_1799(MimicBridge.ITEM_FLOOR_MIC),
                new class_1799(MimicBridge.ITEM_MIC_REMOTE)
        ));

        CommandRegistrationCallback.EVENT.register((dispatcher, reg, env) -> {
            registerRoot(dispatcher, "mimic");
            registerRoot(dispatcher, "cnmimic");
        });

        ServerTickEvents.END_SERVER_TICK.register(server -> {
            checkAutoHotReload(server);
            if (!MimicHubCompat.isEnabled(MimicBridge.MOD_ID)) return;
            MimicHotEngine e = MimicBridge.getEngine();
            if (e != null) e.onServerTick(server);
        });

        ServerPlayNetworking.registerGlobalReceiver(MimicBridge.C2S_ACTION, (server, player, handler, buf, sender) -> {
            String action = buf.method_19772();
            String payload = buf.method_19772();
            server.execute(() -> {
                if (!MimicHubCompat.isEnabled(MimicBridge.MOD_ID)) return;
                MimicHotEngine e = MimicBridge.getEngine();
                if (e != null) e.onServerReceiveAction(player, action, payload);
            });
        });

        ensureHotEngineLoaded("shell-main-init");
    }

    @Override
    public void onInitializeClient() {
        if (clientInit) return;
        clientInit = true;

        MimicHubCompat.registerClient();
        BlockEntityRendererRegistry.register(MimicBridge.BE_FLOOR_MIC, FloorMicBlockEntityRenderer::new);
        HudRenderCallback.EVENT.register((drawContext, tickDelta) -> {
            if (!MimicHubCompat.isEnabled(MimicBridge.MOD_ID)) return;
            MimicHotEngine e = MimicBridge.getEngine();
            if (e != null) e.renderHudOverlay(drawContext, tickDelta);
        });

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (!MimicHubCompat.isEnabled(MimicBridge.MOD_ID)) return;
            MimicHotEngine e = MimicBridge.getEngine();
            if (e != null) e.onClientTick();
        });

        ClientPlayNetworking.registerGlobalReceiver(MimicBridge.S2C_ACTION, (client, handler, buf, sender) -> {
            String action = buf.method_19772();
            String payload = buf.method_19772();
            client.execute(() -> {
                MimicHotEngine e = MimicBridge.getEngine();
                if (e != null) e.onClientReceiveAction(action, payload);
            });
        });

        ClientPlayNetworking.registerGlobalReceiver(MimicBridge.S2C_AUDIO_CHUNK, (client, handler, buf, sender) -> {
            String key = buf.method_19772();
            int idx = buf.method_10816();
            int total = buf.method_10816();
            byte[] data = buf.method_10795();
            client.execute(() -> {
                MimicHotEngine e = MimicBridge.getEngine();
                if (e != null) e.onClientReceiveAudioChunk(key, idx, total, data);
            });
        });

        ClientPlayNetworking.registerGlobalReceiver(MimicBridge.S2C_HOT_RELOAD, (client, handler, buf, sender) -> {
            String reason = buf.method_19772();
            client.execute(() -> {
                reloadHotEngine("s2c:" + reason);
                MimicHotEngine e = MimicBridge.getEngine();
                if (e != null) e.reloadTexturesFromDisk();
            });
        });

        ensureHotEngineLoaded("shell-client-init");
    }

    private void registerRoot(CommandDispatcher<class_2168> dispatcher, String name) {
        dispatcher.register(class_2170.method_9247(name)
                .executes(ctx -> dispatchCmd(ctx, "help", ""))
                .then(class_2170.method_9244("sub", StringArgumentType.word())
                        .executes(ctx -> dispatchCmd(ctx, StringArgumentType.getString(ctx, "sub"), ""))
                        .then(class_2170.method_9244("arg", StringArgumentType.greedyString())
                                .executes(ctx -> dispatchCmd(ctx, StringArgumentType.getString(ctx, "sub"),
                                        StringArgumentType.getString(ctx, "arg"))))));
    }

    private int dispatchCmd(CommandContext<class_2168> ctx, String sub, String arg) {
        class_2168 src = ctx.getSource();
        MinecraftServer server = src.method_9211();
        class_3222 player = null;
        try { player = src.method_9207(); } catch (Throwable ignored) {}

        if ("reload".equalsIgnoreCase(sub)) {
            boolean ok = reloadHotEngine("cmd:/mimic reload");
            if (server != null) {
                for (class_3222 p : server.method_3760().method_14571()) {
                    class_2540 buf = PacketByteBufs.create();
                    buf.method_10814("cmd:/mimic reload");
                    ServerPlayNetworking.send(p, MimicBridge.S2C_HOT_RELOAD, buf);
                }
            }
            if (player != null) {
                player.method_7353(class_2561.method_43470(ok ? "§a[模仿派对] 热重载成功！" : "§c[模仿派对] 热重载失败，请查看日志。"), false);
            }
            return ok ? 1 : 0;
        }

        MimicHotEngine e = MimicBridge.getEngine();
        return (e != null) ? e.executeCommand(player, server, sub, arg) : 0;
    }

    private void checkAutoHotReload(MinecraftServer server) {
        if (++autoWatchTicks < 20) return;
        autoWatchTicks = 0;
        try {
            Path p = resolveHotJarPath();
            if (p != null && Files.isRegularFile(p)) {
                long mtime = Files.getLastModifiedTime(p).toMillis();
                if (lastKnownHotMtime > 0L && mtime > lastKnownHotMtime) {
                    if (reloadHotEngine("auto-watch")) {
                        for (class_3222 pl : server.method_3760().method_14571()) {
                            class_2540 buf = PacketByteBufs.create();
                            buf.method_10814("auto-watch");
                            ServerPlayNetworking.send(pl, MimicBridge.S2C_HOT_RELOAD, buf);
                        }
                    }
                }
            }
        } catch (Throwable ignored) {}
    }

    private static Path resolveHotJarPath() {
        Path dev = Path.of("E:\\cursorProject\\mc-cn-mimic\\build\\libs\\mc-cn-mimic-hot.jar");
        if (Files.isRegularFile(dev)) return dev;
        Path cfgDir = FabricLoader.getInstance().getConfigDir().resolve("cnmimic");
        Path staged = cfgDir.resolve("hot.jar");
        try {
            if (!Files.isRegularFile(staged)) {
                Files.createDirectories(cfgDir);
                try (InputStream in = MimicShellMod.class.getResourceAsStream("/hot-bundle/mc-cn-mimic-hot.jar")) {
                    if (in != null) Files.copy(in, staged, StandardCopyOption.REPLACE_EXISTING);
                }
            }
        } catch (Throwable ignored) {}
        return Files.isRegularFile(staged) ? staged : null;
    }

    private static synchronized void ensureHotEngineLoaded(String reason) {
        if (MimicBridge.getEngine() == null) reloadHotEngine(reason);
    }

    public static synchronized boolean reloadHotEngine(String reason) {
        try {
            Path src = resolveHotJarPath();
            if (src == null || !Files.isRegularFile(src)) return false;
            lastKnownHotMtime = Files.getLastModifiedTime(src).toMillis();

            Path tmpDir = FabricLoader.getInstance().getConfigDir().resolve("cnmimic").resolve("hot_tmp");
            Files.createDirectories(tmpDir);
            Path copy = tmpDir.resolve("hot-" + System.currentTimeMillis() + ".jar");
            Files.copy(src, copy, StandardCopyOption.REPLACE_EXISTING);

            ChildFirstHotLoader nextLoader = new ChildFirstHotLoader(new URL[]{copy.toUri().toURL()}, MimicShellMod.class.getClassLoader());
            Class<?> cls = nextLoader.loadClass("com.cnmimic.hot.MimicHotEngineImpl");
            MimicHotEngine next = (MimicHotEngine) cls.getDeclaredConstructor().newInstance();

            MimicHotEngine prev = MimicBridge.getEngine();
            ChildFirstHotLoader prevLoader = currentLoader;
            if (prev != null) {
                try { prev.onHotUnloading(); } catch (Throwable ignored) {}
            }

            MimicBridge.setEngine(next);
            currentLoader = nextLoader;
            next.onHotLoaded(reason);

            if (prevLoader != null) {
                Thread closer = new Thread(() -> {
                    try { Thread.sleep(2000L); prevLoader.close(); } catch (Throwable ignored) {}
                }, "CnMimic-OldLoaderClose");
                closer.setDaemon(true);
                closer.start();
            }
            return true;
        } catch (Throwable t) {
            System.err.println("[CnMimic] Failed loading hot engine: " + t.getMessage());
            t.printStackTrace();
            return false;
        }
    }
}
