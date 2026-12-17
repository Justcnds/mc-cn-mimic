package com.cnmimic.hot;

import com.cnmimic.shell.FloorMicBlock;
import com.cnmimic.shell.FloorMicBlockEntity;
import com.cnmimic.shell.MimicBridge;
import com.cnmimic.shell.MimicHotEngine;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.class_1268;
import net.minecraft.class_1269;
import net.minecraft.class_1271;
import net.minecraft.class_1657;
import net.minecraft.class_1799;
import net.minecraft.class_1836;
import net.minecraft.class_1838;
import net.minecraft.class_1921;
import net.minecraft.class_1937;
import net.minecraft.class_2338;
import net.minecraft.class_2350;
import net.minecraft.class_2487;
import net.minecraft.class_2540;
import net.minecraft.class_2561;
import net.minecraft.class_2586;
import net.minecraft.class_2680;
import net.minecraft.class_2960;
import net.minecraft.class_310;
import net.minecraft.class_3218;
import net.minecraft.class_3222;
import net.minecraft.class_327;
import net.minecraft.class_332;
import net.minecraft.class_437;
import net.minecraft.class_4587;
import net.minecraft.class_4588;
import net.minecraft.class_4597;
import net.minecraft.class_4608;
import net.minecraft.class_7833;
import net.minecraft.class_811;
import net.minecraft.server.MinecraftServer;
import org.joml.Matrix4f;
import org.joml.Quaternionf;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Hot Engine implementation for Mimic Party ("模仿派对").
 * Handles multi-mic remote linking, strict round lockout state machine,
 * exact audio sync & playback, live mic recording + pure-Java similarity scoring,
 * minimalist 3D score billboard rendering, and Blender 3D item/block rendering.
 */
public class MimicHotEngineImpl implements MimicHotEngine {

    // ==================== Server-side Linked Group State ====================

    private static final class GroupSession {
        final int groupId;
        final Set<class_2338> mics = new LinkedHashSet<>();
        String currentSoundKey = "";
        String lastCompletedSoundKey = "";

        GroupSession(int groupId) {
            this.groupId = groupId;
        }
    }

    private final AtomicInteger nextGroupId = new AtomicInteger(1);
    private final Map<Integer, GroupSession> groupSessions = new HashMap<>();
    private final Map<class_2338, Long> activeStartMs = new HashMap<>();
    private final Map<class_2338, String> standaloneLastSound = new HashMap<>();

    // ==================== Client-side Recording & Audio Chunk State ====================

    private enum ClientPhase { IDLE, LOADING_REF, PLAYING_REF, COUNTDOWN, STARTING_MIC, RECORDING, SCORING }

    private volatile ClientPhase clientPhase = ClientPhase.IDLE;
    private volatile class_2338 activeMicPos = null;
    private volatile String activeSoundKey = "";
    private volatile float[] activeRefPcm = null;
    private volatile float[] activeRefWave = null;
    private volatile long activeRecTotalMs = 2000L;
    private volatile long phaseStartMs = 0L;
    private volatile long phaseEndMs = 0L;
    private volatile int lastCountdownShown = -1;
    private volatile long audioLoadStartedMs = 0L;
    private final MicRecorder recorder = new MicRecorder();
    private static final int WAVE_BINS = 88;

    // Reassembly buffer for chunked custom audio sent over S2C_AUDIO_CHUNK
    private static final class ChunkAssembly {
        final int total;
        final byte[][] parts;
        int received = 0;

        ChunkAssembly(int total) {
            this.total = total;
            this.parts = new byte[total][];
        }
    }
    private final Map<String, ChunkAssembly> incomingChunks = new ConcurrentHashMap<>();

    // ==================== Lifecycle ====================

    private volatile long lastRenderTickMs = 0L;
    private volatile long lastServerTickMs = 0L;
    private volatile Thread renderThreadRef = null;
    private volatile Thread serverThreadRef = null;
    private volatile boolean watchdogStarted = false;

    private void ensureWatchdog() {
        if (watchdogStarted) return;
        watchdogStarted = true;
        Thread wd = new Thread(() -> {
            while (watchdogStarted) {
                try {
                    Thread.sleep(500L);
                    long now = System.currentTimeMillis();
                    if (clientPhase != ClientPhase.IDLE && lastRenderTickMs > 0 && now - lastRenderTickMs > 1200L) {
                        Thread rt = renderThreadRef;
                        if (rt != null) {
                            System.err.println("[CnMimic-WATCHDOG] Render thread stalled for " + (now - lastRenderTickMs) + "ms! Phase=" + clientPhase);
                            for (StackTraceElement ste : rt.getStackTrace()) {
                                System.err.println("  [RT] " + ste);
                            }
                        }
                        Thread st = serverThreadRef;
                        if (st != null && lastServerTickMs > 0 && now - lastServerTickMs > 1200L) {
                            System.err.println("[CnMimic-WATCHDOG] Server thread stalled for " + (now - lastServerTickMs) + "ms!");
                            for (StackTraceElement ste : st.getStackTrace()) {
                                System.err.println("  [ST] " + ste);
                            }
                        }
                        Thread.sleep(2000L);
                    }
                } catch (Throwable ignored) {}
            }
        }, "CnMimic-Watchdog");
        wd.setDaemon(true);
        wd.start();
    }

    @Override
    public void onHotLoaded(String reason) {
        MimicConfig.get();
        ensureWatchdog();
        System.out.println("[CnMimic] Hot engine loaded (" + reason + ")");
    }

    @Override
    public void onHotUnloading() {
        watchdogStarted = false;
        Thread stopT = new Thread(recorder::stopAndDiscard, "CnMimic-UnloadStop");
        stopT.setDaemon(true);
        stopT.start();
        clientPhase = ClientPhase.IDLE;
        activeMicPos = null;
        try { BlenderMicMesh.destroyGl(); } catch (Throwable ignored) {}
    }

    @Override
    public void reloadTexturesFromDisk() {
        try { BlenderMicMesh.destroyGl(); } catch (Throwable ignored) {}
        VanillaAndCustomSoundBank.clearCaches();
    }

    @Override
    public void onServerTick(MinecraftServer server) {
        serverThreadRef = Thread.currentThread();
        lastServerTickMs = System.currentTimeMillis();
        if (activeStartMs.isEmpty()) return;
        long now = System.currentTimeMillis();
        Iterator<Map.Entry<class_2338, Long>> it = activeStartMs.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<class_2338, Long> e = it.next();
            if (now - e.getValue() > 26_000L) {
                class_2338 pos = e.getKey();
                it.remove();
                // Safety timeout: revert stalled ACTIVE mic back to IDLE so groups never deadlock
                for (class_3218 world : server.method_3738()) {
                    class_2586 be = world.method_8321(pos);
                    if (be instanceof FloorMicBlockEntity mic && mic.getRoundState() == FloorMicBlockEntity.STATE_ACTIVE) {
                        mic.setStateAndScore(FloorMicBlockEntity.STATE_IDLE, mic.getCurrentSoundKey(), -1, "");
                    }
                }
            }
        }
    }

    @Override
    public void forceCleanupOnDisable(MinecraftServer server) {
        recorder.stopAndDiscard();
        clientPhase = ClientPhase.IDLE;
        activeMicPos = null;
        activeStartMs.clear();
    }

    // ==================== Commands ====================

    @Override
    public int executeCommand(class_3222 sender, MinecraftServer server, String sub, String arg) {
        if ("give".equalsIgnoreCase(sub) && sender != null) {
            sender.method_31548().method_7394(new class_1799(MimicBridge.ITEM_FLOOR_MIC));
            sender.method_31548().method_7394(new class_1799(MimicBridge.ITEM_MIC_REMOTE));
            sender.method_7353(class_2561.method_43470("§a[模仿派对] 已发放落地麦克风与麦克风连接遥控器！"), false);
            return 1;
        }
        if ("reset".equalsIgnoreCase(sub)) {
            for (GroupSession gs : groupSessions.values()) {
                gs.currentSoundKey = "";
                for (class_3218 w : server.method_3738()) {
                    for (class_2338 p : gs.mics) {
                        class_2586 be = w.method_8321(p);
                        if (be instanceof FloorMicBlockEntity mic) {
                            mic.setStateAndScore(FloorMicBlockEntity.STATE_IDLE, "", -1, "");
                        }
                    }
                }
            }
            activeStartMs.clear();
            if (sender != null) {
                sender.method_7353(class_2561.method_43470("§e[模仿派对] 已重置所有麦克风状态。"), false);
            }
            return 1;
        }
        if (sender != null) {
            sender.method_7353(class_2561.method_43470("§6[模仿派对] §f/mimic give §7发放物品 | §f/mimic reset §7重置分组 | §f/mimic reload §7热重载"), false);
        }
        return 1;
    }

    // ==================== Floor Mic Block Interaction ====================

    @Override
    public class_1269 onFloorMicUse(class_2680 state, class_1937 world, class_2338 pos, class_1657 player, class_1268 hand) {
        if (hand != class_1268.field_5808) return class_1269.field_5811;
        // If player is holding the Mic Remote, defer to MicRemoteItem.useOnBlock
        if (player.method_5998(hand).method_7909() == MimicBridge.ITEM_MIC_REMOTE) {
            return class_1269.field_5811;
        }
        if (world.field_9236) {
            return class_1269.field_5812;
        }
        if (!(player instanceof class_3222 serverPlayer)) return class_1269.field_5812;
        class_2586 rawBe = world.method_8321(pos);
        if (!(rawBe instanceof FloorMicBlockEntity mic)) return class_1269.field_5811;

        String playerUuid = serverPlayer.method_5667().toString();

        // If this mic is currently ACTIVE:
        if (mic.getRoundState() == FloorMicBlockEntity.STATE_ACTIVE) {
            if (playerUuid.equals(mic.getActivePlayerUuid())) {
                // Same player right-clicked again -> stop recording early!
                sendS2CAction(serverPlayer, "stop_early", String.valueOf(pos.method_10063()));
            }
            return class_1269.field_5812;
        }

        int gid = mic.getGroupId();
        if (gid <= 0) {
            // Standalone mic: always pick a fresh random sound
            String prev = standaloneLastSound.getOrDefault(pos, "");
            String soundKey = VanillaAndCustomSoundBank.pickRandomSoundKey(MimicConfig.get().enabledGroups, prev);
            standaloneLastSound.put(pos, soundKey);
            startChallengeOnMic(world, pos, mic, serverPlayer, soundKey);
            return class_1269.field_5812;
        }

        // Linked Group Mic
        GroupSession session = getOrCreateSession(gid);
        session.mics.add(pos.method_10062());
        List<FloorMicBlockEntity> liveMics = collectLiveGroupMics(world, session);

        // Check if EVERY mic in the group is already STATE_DONE
        boolean allDone = !liveMics.isEmpty();
        for (FloorMicBlockEntity m : liveMics) {
            if (m.getRoundState() != FloorMicBlockEntity.STATE_DONE) {
                allDone = false;
                break;
            }
        }

        if (allDone) {
            // Everyone finished! Start a brand-new round with a fresh random sound
            String nextSound = VanillaAndCustomSoundBank.pickRandomSoundKey(
                    MimicConfig.get().enabledGroups, session.currentSoundKey);
            session.lastCompletedSoundKey = session.currentSoundKey;
            session.currentSoundKey = nextSound;
            for (FloorMicBlockEntity m : liveMics) {
                m.setStateAndScore(FloorMicBlockEntity.STATE_IDLE, nextSound, -1, "");
            }
            startChallengeOnMic(world, pos, mic, serverPlayer, nextSound);
            return class_1269.field_5812;
        }

        // STRICT LOCKOUT RULE:
        // If this mic is already DONE while another mic in the same group is NOT DONE, right-clicking does NOTHING!
        if (mic.getRoundState() == FloorMicBlockEntity.STATE_DONE) {
            return class_1269.field_5812;
        }

        // Otherwise this mic is IDLE: use the group's shared sound (or draw one if first mic of the round)
        if (session.currentSoundKey == null || session.currentSoundKey.isEmpty()) {
            session.currentSoundKey = VanillaAndCustomSoundBank.pickRandomSoundKey(
                    MimicConfig.get().enabledGroups, session.lastCompletedSoundKey);
            for (FloorMicBlockEntity m : liveMics) {
                if (m.getRoundState() == FloorMicBlockEntity.STATE_IDLE) {
                    m.setStateAndScore(FloorMicBlockEntity.STATE_IDLE, session.currentSoundKey, -1, "");
                }
            }
        }
        startChallengeOnMic(world, pos, mic, serverPlayer, session.currentSoundKey);
        return class_1269.field_5812;
    }

    @Override
    public void onFloorMicBreak(class_1937 world, class_2338 pos, class_2680 state, class_1657 player) {
        if (world.field_9236) return;
        activeStartMs.remove(pos);
        standaloneLastSound.remove(pos);
        for (GroupSession gs : groupSessions.values()) {
            gs.mics.remove(pos);
        }
    }

    private void startChallengeOnMic(class_1937 world, class_2338 pos, FloorMicBlockEntity mic,
                                     class_3222 player, String soundKey) {
        String uuid = player.method_5667().toString();
        mic.setStateAndScore(FloorMicBlockEntity.STATE_ACTIVE, soundKey, -1, uuid);
        activeStartMs.put(pos.method_10062(), System.currentTimeMillis());

        // Find all players within 24 blocks to sync custom audio & play reference sound
        List<class_3222> nearby = new ArrayList<>();
        if (world instanceof class_3218 sw) {
            for (class_3222 p : sw.method_18456()) {
                if (p.method_5649(pos.method_10263() + 0.5, pos.method_10264() + 1.0, pos.method_10260() + 0.5) <= 24.0 * 24.0) {
                    nearby.add(p);
                }
            }
        }
        if (!nearby.contains(player)) nearby.add(player);

        // If custom sound, stream raw file bytes to nearby clients
        if (soundKey.startsWith("custom:")) {
            byte[] raw = VanillaAndCustomSoundBank.readServerCustomBytes(soundKey);
            if (raw != null && raw.length > 0) {
                for (class_3222 p : nearby) {
                    sendCustomAudioChunks(p, soundKey, raw);
                }
            }
        }

        // Trigger active challenge on the player who right-clicked
        String payload = pos.method_10063() + "|" + soundKey;
        sendS2CAction(player, "start_challenge", payload);

        // Play the reference sound for other nearby spectators too
        for (class_3222 p : nearby) {
            if (p != player) {
                sendS2CAction(p, "play_ref_nearby", payload);
            }
        }
    }

    private void sendCustomAudioChunks(class_3222 player, String soundKey, byte[] raw) {
        final int chunkSize = 24000;
        int total = Math.max(1, (raw.length + chunkSize - 1) / chunkSize);
        for (int i = 0; i < total; i++) {
            int off = i * chunkSize;
            int len = Math.min(chunkSize, raw.length - off);
            byte[] part = new byte[len];
            System.arraycopy(raw, off, part, 0, len);
            class_2540 buf = PacketByteBufs.create();
            buf.method_10814(soundKey);
            buf.method_10804(i);
            buf.method_10804(total);
            buf.method_10813(part);
            ServerPlayNetworking.send(player, MimicBridge.S2C_AUDIO_CHUNK, buf);
        }
    }

    // ==================== Remote Controller Interaction ====================

    @Override
    public class_1271<class_1799> onRemoteUse(class_1937 world, class_1657 player, class_1268 hand) {
        class_1799 stack = player.method_5998(hand);
        if (world.field_9236) return class_1271.method_22427(stack);

        class_2487 nbt = stack.method_7948();
        int gid = nbt.method_10545("GroupId") ? nbt.method_10550("GroupId") : -1;

        if (player.method_5715()) {
            // Shift+Right-Click in air: force-reset the linked group
            if (gid > 0) {
                GroupSession session = groupSessions.get(gid);
                if (session != null) {
                    session.currentSoundKey = "";
                    List<FloorMicBlockEntity> live = collectLiveGroupMics(world, session);
                    for (FloorMicBlockEntity m : live) {
                        m.setStateAndScore(FloorMicBlockEntity.STATE_IDLE, "", -1, "");
                        activeStartMs.remove(m.method_11016());
                    }
                    player.method_7353(class_2561.method_43470("§e[遥控器] 已重置第 " + gid + " 组（" + live.size() + " 台麦克风）"), true);
                }
            } else {
                player.method_7353(class_2561.method_43470("§7[遥控器] 请先右键落地麦克风进行连接"), true);
            }
        } else {
            // Normal Right-Click in air: create a fresh group ID for a new set of mics
            int newGid = allocateNextGroupId();
            nbt.method_10569("GroupId", newGid);
            player.method_7353(class_2561.method_43470("§b[遥控器] 已切换到新分组 #" + newGid + "，右键麦克风即可绑定"), true);
        }
        return class_1271.method_22427(stack);
    }

    @Override
    public class_1269 onRemoteUseOnBlock(class_1838 ctx) {
        class_1937 world = ctx.method_8045();
        class_2338 pos = ctx.method_8037();
        class_1657 player = ctx.method_8036();
        if (player == null) return class_1269.field_5811;
        if (!world.method_8320(pos).method_27852(MimicBridge.BLOCK_FLOOR_MIC)) {
            return class_1269.field_5811;
        }
        if (world.field_9236) return class_1269.field_5812;

        class_2586 rawBe = world.method_8321(pos);
        if (!(rawBe instanceof FloorMicBlockEntity mic)) return class_1269.field_5811;

        class_1799 stack = ctx.method_8041();
        class_2487 nbt = stack.method_7948();

        if (player.method_5715()) {
            // Shift+Right-Click on mic: unlink from group
            int oldGid = mic.getGroupId();
            if (oldGid > 0) {
                GroupSession old = groupSessions.get(oldGid);
                if (old != null) old.mics.remove(pos);
            }
            mic.setGroupId(-1);
            mic.setStateAndScore(FloorMicBlockEntity.STATE_IDLE, "", -1, "");
            activeStartMs.remove(pos);
            player.method_7353(class_2561.method_43470("§7[遥控器] 已解除该麦克风的连接"), true);
            return class_1269.field_5812;
        }

        int gid = nbt.method_10545("GroupId") ? nbt.method_10550("GroupId") : -1;
        if (gid <= 0) {
            gid = allocateNextGroupId();
            nbt.method_10569("GroupId", gid);
        }

        // Remove from any previous group
        int prevGid = mic.getGroupId();
        if (prevGid > 0 && prevGid != gid) {
            GroupSession old = groupSessions.get(prevGid);
            if (old != null) old.mics.remove(pos);
        }

        GroupSession session = getOrCreateSession(gid);
        session.mics.add(pos.method_10062());
        mic.setGroupId(gid);
        mic.setStateAndScore(FloorMicBlockEntity.STATE_IDLE, session.currentSoundKey, -1, "");
        activeStartMs.remove(pos);

        List<FloorMicBlockEntity> live = collectLiveGroupMics(world, session);
        player.method_7353(class_2561.method_43470("§a[遥控器] 已连接至第 " + gid + " 组（当前共 " + live.size() + " 台麦克风）"), true);
        return class_1269.field_5812;
    }

    @Override
    public void appendRemoteTooltip(class_1799 stack, class_1937 world, List<class_2561> tooltip, class_1836 ctx) {
        class_2487 nbt = stack.method_7969();
        int gid = (nbt != null && nbt.method_10545("GroupId")) ? nbt.method_10550("GroupId") : -1;
        if (gid > 0) {
            tooltip.add(class_2561.method_43470("§b当前连接分组：#" + gid));
        } else {
            tooltip.add(class_2561.method_43470("§7当前未绑定分组（右键麦克风自动建组）"));
        }
        tooltip.add(class_2561.method_43470("§7右键麦克风：加入当前分组"));
        tooltip.add(class_2561.method_43470("§7潜行+右键麦克风：解除连接"));
        tooltip.add(class_2561.method_43470("§7潜行+右键空气：强制重置该组"));
    }

    private int allocateNextGroupId() {
        int id = nextGroupId.getAndIncrement();
        while (groupSessions.containsKey(id)) {
            id = nextGroupId.getAndIncrement();
        }
        return id;
    }

    private GroupSession getOrCreateSession(int gid) {
        return groupSessions.computeIfAbsent(gid, GroupSession::new);
    }

    private List<FloorMicBlockEntity> collectLiveGroupMics(class_1937 world, GroupSession session) {
        List<FloorMicBlockEntity> live = new ArrayList<>();
        Iterator<class_2338> it = session.mics.iterator();
        while (it.hasNext()) {
            class_2338 p = it.next();
            class_2586 be = world.method_8321(p);
            if (be instanceof FloorMicBlockEntity mic && mic.getGroupId() == session.groupId) {
                live.add(mic);
            } else if (world.method_8393(p.method_10263() >> 4, p.method_10260() >> 4)) {
                it.remove();
            }
        }
        return live;
    }

    // ==================== Network Packets ====================

    private void sendS2CAction(class_3222 player, String action, String payload) {
        class_2540 buf = PacketByteBufs.create();
        buf.method_10814(action);
        buf.method_10814(payload == null ? "" : payload);
        ServerPlayNetworking.send(player, MimicBridge.S2C_ACTION, buf);
    }

    private void sendC2SAction(String action, String payload) {
        class_2540 buf = PacketByteBufs.create();
        buf.method_10814(action);
        buf.method_10814(payload == null ? "" : payload);
        ClientPlayNetworking.send(MimicBridge.C2S_ACTION, buf);
    }

    @Override
    public void onServerReceiveAction(class_3222 player, String action, String payload) {
        if ("submit_score".equals(action)) {
            String[] parts = payload.split("\\|");
            if (parts.length < 2) return;
            try {
                class_2338 pos = class_2338.method_10092(Long.parseLong(parts[0]));
                int score = Math.max(0, Math.min(100, Integer.parseInt(parts[1])));
                class_2586 rawBe = player.method_37908().method_8321(pos);
                if (rawBe instanceof FloorMicBlockEntity mic) {
                    if (player.method_5667().toString().equals(mic.getActivePlayerUuid())) {
                        mic.setStateAndScore(FloorMicBlockEntity.STATE_DONE, mic.getCurrentSoundKey(), score, "");
                        activeStartMs.remove(pos);
                    }
                }
            } catch (Throwable ignored) {}
        } else if ("cancel_challenge".equals(action)) {
            try {
                class_2338 pos = class_2338.method_10092(Long.parseLong(payload));
                class_2586 rawBe = player.method_37908().method_8321(pos);
                if (rawBe instanceof FloorMicBlockEntity mic) {
                    if (player.method_5667().toString().equals(mic.getActivePlayerUuid())) {
                        mic.setStateAndScore(FloorMicBlockEntity.STATE_IDLE, mic.getCurrentSoundKey(), -1, "");
                        activeStartMs.remove(pos);
                    }
                }
            } catch (Throwable ignored) {}
        }
    }

    @Override
    public void onClientReceiveAudioChunk(String soundKey, int chunkIndex, int totalChunks, byte[] data) {
        if (totalChunks <= 1) {
            VanillaAndCustomSoundBank.storeSyncedCustomBytes(soundKey, data);
            return;
        }
        ChunkAssembly asm = incomingChunks.computeIfAbsent(soundKey, k -> new ChunkAssembly(totalChunks));
        if (chunkIndex >= 0 && chunkIndex < asm.total && asm.parts[chunkIndex] == null) {
            asm.parts[chunkIndex] = data;
            asm.received++;
            if (asm.received >= asm.total) {
                incomingChunks.remove(soundKey);
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                for (byte[] p : asm.parts) {
                    if (p != null) out.writeBytes(p);
                }
                VanillaAndCustomSoundBank.storeSyncedCustomBytes(soundKey, out.toByteArray());
            }
        }
    }

    @Override
    public void onClientReceiveAction(String action, String payload) {
        if ("start_challenge".equals(action)) {
            String[] parts = payload.split("\\|", 2);
            if (parts.length < 2) return;
            try {
                class_2338 pos = class_2338.method_10092(Long.parseLong(parts[0]));
                String soundKey = parts[1];
                beginClientChallenge(pos, soundKey);
            } catch (Throwable ignored) {}
        } else if ("play_ref_nearby".equals(action)) {
            String[] parts = payload.split("\\|", 2);
            if (parts.length < 2) return;
            String soundKey = parts[1];
            Thread t = new Thread(() -> {
                float[] pcm = VanillaAndCustomSoundBank.loadClientPcm16k(soundKey);
                if (pcm != null && pcm.length > 0) {
                    VanillaAndCustomSoundBank.playSoundKeyClient(soundKey, pcm, 0.72f);
                }
            }, "CnMimic-NearbyPlay");
            t.setDaemon(true);
            t.start();
        } else if ("stop_early".equals(action)) {
            if (clientPhase == ClientPhase.RECORDING) {
                finishRecordingAndScore();
            }
        }
    }

    // ==================== Client Recording & Scoring State Machine ====================

    private void beginClientChallenge(class_2338 pos, String soundKey) {
        this.activeMicPos = pos;
        this.activeSoundKey = soundKey;
        this.activeRefPcm = null;
        this.lastCountdownShown = -1;
        this.clientPhase = ClientPhase.LOADING_REF;
        this.audioLoadStartedMs = System.currentTimeMillis();

        Thread loader = new Thread(() -> {
            long t0 = System.currentTimeMillis();
            recorder.stopAndDiscard();
            // Wait briefly if custom audio chunks are still arriving
            float[] pcm = null;
            for (int attempt = 0; attempt < 25; attempt++) {
                pcm = VanillaAndCustomSoundBank.loadClientPcm16k(soundKey);
                if (pcm != null && pcm.length > 0) break;
                try { Thread.sleep(60L); } catch (InterruptedException ignored) { break; }
            }
            if (clientPhase != ClientPhase.LOADING_REF || !soundKey.equals(activeSoundKey)) return;
            if (pcm == null || pcm.length == 0) {
                System.err.println("[CnMimic] Failed loading PCM for " + soundKey);
                clientPhase = ClientPhase.IDLE;
                sendC2SAction("cancel_challenge", String.valueOf(pos.method_10063()));
                return;
            }
            System.out.println("[CnMimic] Loaded " + soundKey + " (" + pcm.length + " samples) in " + (System.currentTimeMillis() - t0) + "ms");
            activeRefPcm = pcm;
            activeRefWave = MicRecorder.computeWaveform(pcm, WAVE_BINS);
            long refMs = Math.max(450L, (long) (pcm.length * 1000.0 / AudioSimilarityEngine.SAMPLE_RATE));
            VanillaAndCustomSoundBank.playSoundKeyClient(soundKey, pcm, 0.92f);
            long now = System.currentTimeMillis();
            phaseStartMs = now;
            phaseEndMs = now + refMs + 180L;
            clientPhase = ClientPhase.PLAYING_REF;
        }, "CnMimic-RefLoader");
        loader.setDaemon(true);
        loader.start();
    }

    @Override
    public void onClientTick() {
        renderThreadRef = Thread.currentThread();
        lastRenderTickMs = System.currentTimeMillis();
        if (clientPhase == ClientPhase.IDLE) return;
        class_310 mc = class_310.method_1551();
        if (mc == null || mc.field_1687 == null || mc.field_1724 == null) {
            Thread stopT = new Thread(recorder::stopAndDiscard, "CnMimic-LeaveStop");
            stopT.setDaemon(true);
            stopT.start();
            clientPhase = ClientPhase.IDLE;
            return;
        }

        long now = System.currentTimeMillis();
        MimicConfig cfg = MimicConfig.get();

        switch (clientPhase) {
            case LOADING_REF -> {
                if (now - audioLoadStartedMs > 4000L) {
                    clientPhase = ClientPhase.IDLE;
                    if (activeMicPos != null) {
                        sendC2SAction("cancel_challenge", String.valueOf(activeMicPos.method_10063()));
                    }
                }
            }
            case PLAYING_REF -> {
                if (now >= phaseEndMs) {
                    System.out.println("[CnMimic] Phase -> COUNTDOWN");
                    clientPhase = ClientPhase.COUNTDOWN;
                    phaseStartMs = now;
                    phaseEndMs = now + cfg.countdownSeconds * 1000L;
                    lastCountdownShown = -1;
                }
            }
            case COUNTDOWN -> {
                long remMs = phaseEndMs - now;
                if (remMs <= 0) {
                    System.out.println("[CnMimic] Phase -> STARTING_MIC");
                    // Transition to STARTING_MIC and open microphone STRICTLY off the Render thread!
                    clientPhase = ClientPhase.STARTING_MIC;
                    phaseEndMs = now + 5000L;
                    if (cfg.playCountdownBeeps) {
                        VanillaAndCustomSoundBank.playBeepAsync(988f, 110, 0.55f);
                    }
                    final String devName = cfg.preferredMicName;
                    final double bufSec = cfg.recordBufferSeconds;
                    final class_2338 targetPos = this.activeMicPos;
                    final float[] refSnap = this.activeRefPcm;
                    Thread starter = new Thread(() -> {
                        long tMic0 = System.currentTimeMillis();
                        boolean ok = recorder.startRecording(devName);
                        System.out.println("[CnMimic] Mic startRecording=" + ok + " in " + (System.currentTimeMillis() - tMic0) + "ms");
                        if (clientPhase != ClientPhase.STARTING_MIC) {
                            recorder.stopAndDiscard();
                            return;
                        }
                        if (!ok) {
                            clientPhase = ClientPhase.IDLE;
                            if (targetPos != null) {
                                sendC2SAction("submit_score", targetPos.method_10063() + "|0");
                            }
                            return;
                        }
                        long refMs = (refSnap != null) ? (long) (refSnap.length * 1000.0 / AudioSimilarityEngine.SAMPLE_RATE) : 1500L;
                        // Front buffer + reference duration + back buffer (default +1.0s front & +1.0s back = +2.0s)
                        long recMs = Math.max(2200L, Math.min(12000L, refMs + (long) (bufSec * 2000.0)));
                        activeRecTotalMs = recMs;
                        long tStart = System.currentTimeMillis();
                        phaseStartMs = tStart;
                        phaseEndMs = tStart + recMs;
                        clientPhase = ClientPhase.RECORDING;
                    }, "CnMimic-MicStart");
                    starter.setDaemon(true);
                    starter.start();
                } else {
                    int sec = (int) Math.ceil(remMs / 1000.0);
                    if (sec != lastCountdownShown) {
                        lastCountdownShown = sec;
                        System.out.println("[CnMimic] Countdown sec=" + sec);
                        if (cfg.playCountdownBeeps) {
                            VanillaAndCustomSoundBank.playBeepAsync(660f, 80, 0.45f);
                        }
                    }
                }
            }
            case STARTING_MIC -> {
                if (now >= phaseEndMs) {
                    clientPhase = ClientPhase.IDLE;
                    if (activeMicPos != null) {
                        sendC2SAction("cancel_challenge", String.valueOf(activeMicPos.method_10063()));
                    }
                }
            }
            case RECORDING -> {
                if (now >= phaseEndMs) {
                    finishRecordingAndScore();
                }
            }
            default -> {}
        }
    }

    private void finishRecordingAndScore() {
        if (clientPhase != ClientPhase.RECORDING) return;
        clientPhase = ClientPhase.SCORING;
        final class_2338 pos = this.activeMicPos;
        final float[] ref = this.activeRefPcm;
        final String sKey = this.activeSoundKey;

        Thread scorer = new Thread(() -> {
            float[] user = recorder.stopAndGetPcm();
            AudioSimilarityEngine.ScoreResult res = AudioSimilarityEngine.score(ref, user);
            logScoreMonitor(sKey, res);
            clientPhase = ClientPhase.IDLE;
            if (pos != null) {
                sendC2SAction("submit_score", pos.method_10063() + "|" + res.totalScore);
            }
        }, "CnMimic-Scorer");
        scorer.setDaemon(true);
        scorer.start();
    }

    private static void logScoreMonitor(String soundKey, AudioSimilarityEngine.ScoreResult r) {
        try {
            String ts = java.time.LocalTime.now().withNano(0).toString();
            String name = VanillaAndCustomSoundBank.getDisplayName(soundKey);
            String line = String.format(java.util.Locale.ROOT,
                    "[%s] 音效=%s (%s) | 总分=%d | 音高(38%%)=%d 节奏(32%%)=%d 音色(15%%)=%d 时长(15%%)=%d | 原始加权=%.3f 完整度=%.2f 麦音量=%.3f 时长=%.2fs/%.2fs%n",
                    ts, name, soundKey, r.totalScore,
                    r.pitchScore, r.rhythmScore, r.timbreScore, r.durationScore,
                    r.rawWeighted, r.completeness, r.userRms, r.userSec, r.refSec);
            System.out.print("[CnMimic-Monitor] " + line);
            java.nio.file.Path logFile = MimicConfig.getConfigDir().resolve("score_monitor.log");
            java.nio.file.Files.createDirectories(logFile.getParent());
            java.nio.file.Files.writeString(logFile, line, java.nio.charset.StandardCharsets.UTF_8,
                    java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.APPEND);
        } catch (Throwable ignored) {}
    }

    // ==================== 3D Block & Item Rendering ====================

    @Override
    public void renderFloorMicBlock(FloorMicBlockEntity entity, float tickDelta, class_4587 matrices,
                                    class_4597 consumers, int light, int overlay) {
        class_2680 state = entity.method_11010();
        class_2350 facing = class_2350.field_11043;
        try {
            if (state.method_28498(FloorMicBlock.FACING)) {
                facing = state.method_11654(FloorMicBlock.FACING);
            }
        } catch (Throwable ignored) {}

        float yawDeg = switch (facing) {
            case field_11035 -> 0f;    // SOUTH
            case field_11039 -> -90f;  // WEST
            case field_11043 -> 180f;  // NORTH
            case field_11034 -> 90f;   // EAST
            default -> 0f;
        };

        matrices.method_22903();
        matrices.method_46416(0.5f, 0.0f, 0.5f);
        matrices.method_22907(class_7833.field_40716.rotationDegrees(yawDeg));
        BlenderMicMesh.renderFloorMic(matrices, consumers, light, overlay);

        // Status LED accent bar on the mic base front
        renderBaseStatusLed(entity, matrices, consumers);
        matrices.method_22909();

        // Minimalist Floating Score Display (ONLY the 0..100 score above the mic, or subtle countdown/rec dot)
        renderFloatingBillboard(entity, matrices, consumers);
    }

    private void renderBaseStatusLed(FloorMicBlockEntity entity, class_4587 matrices, class_4597 consumers) {
        class_2960 white = BlenderMicMesh.getWhiteTex();
        if (white == null) return;

        int r, g, b;
        boolean isLocalRecording = (clientPhase == ClientPhase.RECORDING && entity.method_11016().equals(activeMicPos));
        int st = entity.getRoundState();
        if (isLocalRecording) {
            float pulse = 0.65f + 0.35f * (float) Math.sin(System.currentTimeMillis() / 120.0);
            r = (int) (255 * pulse); g = 45; b = 55;
        } else if (st == FloorMicBlockEntity.STATE_ACTIVE) {
            r = 255; g = 185; b = 45;
        } else if (st == FloorMicBlockEntity.STATE_DONE) {
            int sc = entity.getLastScore();
            if (sc >= 90) { r = 255; g = 215; b = 60; }
            else if (sc >= 75) { r = 75; g = 240; b = 120; }
            else if (sc >= 50) { r = 70; g = 205; b = 255; }
            else { r = 245; g = 90; b = 90; }
        } else if (entity.getGroupId() > 0) {
            r = 65; g = 215; b = 255;
        } else {
            r = 120; g = 140; b = 160;
        }

        class_4588 vc = consumers.getBuffer(class_1921.method_23580(white));
        Matrix4f m = matrices.method_23760().method_23761();
        org.joml.Matrix3f nm = matrices.method_23760().method_23762();
        // Flush LED strip mounted directly on the front face of the central BaseHub
        float x0 = -0.042f, x1 = 0.042f, y0 = 0.088f, y1 = 0.112f, z = 0.074f;
        int lu = 240, lv = 240;
        vc.method_22918(m, x0, y0, z).method_1336(r, g, b, 255).method_22913(0, 0).method_22922(class_4608.field_21444).method_22921(lu, lv).method_23763(nm, 0, 0, 1).method_1344();
        vc.method_22918(m, x1, y0, z).method_1336(r, g, b, 255).method_22913(1, 0).method_22922(class_4608.field_21444).method_22921(lu, lv).method_23763(nm, 0, 0, 1).method_1344();
        vc.method_22918(m, x1, y1, z).method_1336(r, g, b, 255).method_22913(1, 1).method_22922(class_4608.field_21444).method_22921(lu, lv).method_23763(nm, 0, 0, 1).method_1344();
        vc.method_22918(m, x0, y1, z).method_1336(r, g, b, 255).method_22913(0, 1).method_22922(class_4608.field_21444).method_22921(lu, lv).method_23763(nm, 0, 0, 1).method_1344();
    }

    private void renderFloatingBillboard(FloorMicBlockEntity entity, class_4587 matrices, class_4597 consumers) {
        class_310 mc = class_310.method_1551();
        if (mc == null || mc.field_1772 == null || mc.field_1773 == null) return;

        String text = null;
        int color = 0xFFFFFFFF;
        float scale = 0.036f;

        boolean isLocalActive = entity.method_11016().equals(activeMicPos) && clientPhase != ClientPhase.IDLE;
        if (isLocalActive) {
            if (clientPhase == ClientPhase.COUNTDOWN) {
                int sec = Math.max(1, (int) Math.ceil((phaseEndMs - System.currentTimeMillis()) / 1000.0));
                text = String.valueOf(sec);
                color = 0xFFFFD84D;
                scale = 0.044f;
            } else if (clientPhase == ClientPhase.RECORDING) {
                text = "●";
                color = 0xFFFF4455;
                scale = 0.046f;
            }
        } else if (entity.getLastScore() >= 0) {
            int sc = entity.getLastScore();
            text = String.valueOf(sc);
            if (sc >= 90) color = 0xFFFFD84D;
            else if (sc >= 75) color = 0xFF55FF88;
            else if (sc >= 50) color = 0xFF55DDFF;
            else color = 0xFFFF6666;
            scale = 0.042f;
        }

        if (text == null) return;

        Quaternionf camRot = mc.field_1773.method_19418().method_23767();
        matrices.method_22903();
        matrices.method_46416(0.5f, 1.98f, 0.5f);
        matrices.method_22907(camRot);
        matrices.method_22905(-scale, -scale, scale);

        class_327 font = mc.field_1772;
        float x = -font.method_1727(text) / 2.0f;
        Matrix4f mat = matrices.method_23760().method_23761();
        // Use shadow=false + POLYGON_OFFSET so Iris/Sodium never Z-fight the digits with a shadow or background!
        font.method_27521(text, x, 0f, color, false, mat, consumers,
                class_327.class_6415.field_33995, 0x00000000, 0x00F000F0);
        matrices.method_22909();
    }

    @Override
    public boolean renderMimicItem3D(class_1799 stack, class_811 mode, boolean leftHanded,
                                     class_4587 matrices, class_4597 consumers, int light) {
        boolean isMic = stack.method_7909() == MimicBridge.ITEM_FLOOR_MIC;
        boolean isRemote = stack.method_7909() == MimicBridge.ITEM_MIC_REMOTE;
        if (!isMic && !isRemote) return false;

        matrices.method_22903();
        if (isMic) {
            switch (mode) {
                case field_4317 -> { // GUI
                    matrices.method_46416(0.0f, -0.44f, 0.0f);
                    matrices.method_22907(class_7833.field_40714.rotationDegrees(22f));
                    matrices.method_22907(class_7833.field_40716.rotationDegrees(-35f));
                    matrices.method_22905(0.52f, 0.52f, 0.52f);
                }
                case field_4322, field_4321 -> { // FIRST_PERSON
                    float side = leftHanded ? -1f : 1f;
                    matrices.method_46416(0.08f * side, -0.35f, -0.05f);
                    matrices.method_22907(class_7833.field_40716.rotationDegrees(leftHanded ? 35f : -35f));
                    matrices.method_22905(0.45f, 0.45f, 0.45f);
                }
                case field_4320, field_4323 -> { // THIRD_PERSON
                    matrices.method_46416(0.0f, -0.32f, 0.04f);
                    matrices.method_22907(class_7833.field_40714.rotationDegrees(10f));
                    matrices.method_22905(0.38f, 0.38f, 0.38f);
                }
                case field_4318 -> { // GROUND
                    matrices.method_46416(0.0f, -0.18f, 0.0f);
                    matrices.method_22905(0.28f, 0.28f, 0.28f);
                }
                default -> { // FIXED
                    matrices.method_46416(0.0f, -0.40f, 0.0f);
                    matrices.method_22905(0.48f, 0.48f, 0.48f);
                }
            }
            BlenderMicMesh.renderFloorMic(matrices, consumers, light, class_4608.field_21444);
        } else {
            switch (mode) {
                case field_4317 -> { // GUI
                    matrices.method_46416(0.0f, -0.04f, 0.0f);
                    matrices.method_22907(class_7833.field_40714.rotationDegrees(28f));
                    matrices.method_22907(class_7833.field_40716.rotationDegrees(-35f));
                    matrices.method_22905(1.15f, 1.15f, 1.15f);
                }
                case field_4322, field_4321 -> { // FIRST_PERSON
                    float side = leftHanded ? -1f : 1f;
                    matrices.method_46416(0.06f * side, -0.05f, -0.04f);
                    matrices.method_22907(class_7833.field_40714.rotationDegrees(-18f));
                    matrices.method_22907(class_7833.field_40716.rotationDegrees(leftHanded ? 22f : -22f));
                    matrices.method_22905(0.95f, 0.95f, 0.95f);
                }
                case field_4320, field_4323 -> { // THIRD_PERSON
                    matrices.method_46416(0.0f, -0.05f, 0.02f);
                    matrices.method_22907(class_7833.field_40714.rotationDegrees(15f));
                    matrices.method_22905(0.75f, 0.75f, 0.75f);
                }
                case field_4318 -> { // GROUND
                    matrices.method_46416(0.0f, -0.02f, 0.0f);
                    matrices.method_22905(0.60f, 0.60f, 0.60f);
                }
                default -> { // FIXED
                    matrices.method_46416(0.0f, -0.02f, 0.0f);
                    matrices.method_22905(1.05f, 1.05f, 1.05f);
                }
            }
            BlenderMicMesh.renderRemote(matrices, consumers, light, class_4608.field_21444);
        }
        matrices.method_22909();
        return true;
    }

    @Override
    public void renderHudOverlay(class_332 ctx, float tickDelta) {
        if (clientPhase == ClientPhase.IDLE) return;
        class_310 mc = class_310.method_1551();
        if (mc == null || mc.field_1772 == null) return;

        int sw = mc.method_22683().method_4486();
        int sh = mc.method_22683().method_4502();

        int barW = 244;
        int barH = 44;
        int x = (sw - barW) / 2;
        int y = sh - 82;

        int borderCol = switch (clientPhase) {
            case RECORDING -> 0xFFEE4455;
            case COUNTDOWN, STARTING_MIC -> 0xFFE8B944;
            default -> 0xFF3DA8D8;
        };
        ctx.method_25294(x, y, x + barW, y + barH, 0xCC0D111A);
        ctx.method_25294(x, y, x + barW, y + 1, borderCol);
        ctx.method_25294(x, y + barH - 1, x + barW, y + barH, borderCol);
        ctx.method_25294(x, y, x + 1, y + barH, borderCol);
        ctx.method_25294(x + barW - 1, y, x + barW, y + barH, borderCol);

        long now = System.currentTimeMillis();
        float progress = 0f;
        String label;
        int labelCol;

        if (clientPhase == ClientPhase.PLAYING_REF) {
            long dur = Math.max(1L, phaseEndMs - phaseStartMs);
            progress = Math.max(0f, Math.min(1f, (now - phaseStartMs) / (float) dur));
            label = "♪ 聆听原声波形";
            labelCol = 0xFF66DDFF;
        } else if (clientPhase == ClientPhase.COUNTDOWN || clientPhase == ClientPhase.STARTING_MIC) {
            int sec = Math.max(1, (int) Math.ceil((phaseEndMs - now) / 1000.0));
            label = (clientPhase == ClientPhase.STARTING_MIC) ? "准备录音..." : ("准备模仿  " + sec);
            labelCol = 0xFFFFD84D;
            long dur = Math.max(1L, phaseEndMs - phaseStartMs);
            progress = Math.max(0f, Math.min(1f, (phaseEndMs - now) / (float) dur));
        } else if (clientPhase == ClientPhase.RECORDING) {
            long dur = Math.max(1L, phaseEndMs - phaseStartMs);
            progress = Math.max(0f, Math.min(1f, (now - phaseStartMs) / (float) dur));
            label = "● 正在模仿（右键可提前结束）";
            labelCol = 0xFFFF6677;
        } else if (clientPhase == ClientPhase.SCORING) {
            label = "正在评分...";
            labelCol = 0xFF77FFAA;
            progress = 1f;
        } else {
            label = "加载音效...";
            labelCol = 0xFF99AABB;
        }

        // Top status label
        int lw = mc.field_1772.method_1727(label);
        ctx.method_25303(mc.field_1772, label, x + (barW - lw) / 2, y + 4, labelCol);

        // Time-domain symmetric audio waveform timeline (DAW / voice-note style!)
        int waveX = x + 10;
        int waveW = barW - 20;
        int waveMidY = y + 26;
        int maxHalfH = 11;

        // Subtle center baseline
        ctx.method_25294(waveX, waveMidY, waveX + waveW, waveMidY + 1, 0x55445566);

        float[] refWave = activeRefWave;
        int bins = WAVE_BINS;
        float colStep = waveW / (float) bins;
        int bw = Math.max(1, (int) Math.floor(colStep) - 1);

        if (clientPhase == ClientPhase.RECORDING) {
            // Draw dimmed reference waveform centered inside the [frontBuf .. ref .. backBuf] window
            int totalSamples = Math.max(1600, (int) (activeRecTotalMs * AudioSimilarityEngine.SAMPLE_RATE / 1000L));
            float[] userWave = recorder.copyLiveWaveformTimeline(bins, totalSamples);
            double bufMs = MimicConfig.get().recordBufferSeconds * 1000.0;
            float refStartRatio = (float) Math.max(0.0, Math.min(0.45, bufMs / Math.max(1.0, activeRecTotalMs)));
            float refEndRatio = 1.0f - refStartRatio;

            for (int i = 0; i < bins; i++) {
                int bx = waveX + Math.round(i * colStep);
                float rPos = i / (float) bins;
                // Dimmed target reference silhouette in the middle section
                if (refWave != null && rPos >= refStartRatio && rPos <= refEndRatio) {
                    int rIdx = Math.min(refWave.length - 1, Math.max(0,
                            Math.round((rPos - refStartRatio) / Math.max(0.01f, refEndRatio - refStartRatio) * (refWave.length - 1))));
                    int rh = Math.max(1, Math.round(refWave[rIdx] * maxHalfH));
                    ctx.method_25294(bx, waveMidY - rh, bx + bw, waveMidY + rh + 1, 0x553BAACC);
                }
                // Bright live recorded voice waveform sweeping left -> right!
                float uv = userWave[i];
                if (uv >= 0f) {
                    int uh = Math.max(1, Math.round(uv * maxHalfH));
                    int uCol = (uv > 0.72f) ? 0xFFFFD24C : 0xFFFF5566;
                    ctx.method_25294(bx, waveMidY - uh, bx + bw, waveMidY + uh + 1, uCol);
                }
            }
            // Playhead vertical cursor
            int headX = waveX + Math.round(waveW * progress);
            ctx.method_25294(headX, waveMidY - maxHalfH - 1, headX + 1, waveMidY + maxHalfH + 2, 0xFFFFFFFF);
        } else if (refWave != null) {
            int headBin = (clientPhase == ClientPhase.PLAYING_REF) ? Math.round(bins * progress) : bins;
            for (int i = 0; i < bins && i < refWave.length; i++) {
                int bx = waveX + Math.round(i * colStep);
                int rh = Math.max(1, Math.round(refWave[i] * maxHalfH));
                int col;
                if (clientPhase == ClientPhase.PLAYING_REF) {
                    col = (i <= headBin) ? 0xFF66EEFF : 0x663A6680;
                } else {
                    col = 0xAA4D99B8;
                }
                ctx.method_25294(bx, waveMidY - rh, bx + bw, waveMidY + rh + 1, col);
            }
            if (clientPhase == ClientPhase.PLAYING_REF) {
                int headX = waveX + Math.round(waveW * progress);
                ctx.method_25294(headX, waveMidY - maxHalfH - 1, headX + 1, waveMidY + maxHalfH + 2, 0xFFFFFFFF);
            }
        }

        // Bottom thin progress bar
        int progW = Math.round((barW - 2) * progress);
        if (progW > 0) {
            ctx.method_25294(x + 1, y + barH - 3, x + 1 + progW, y + barH - 1, borderCol);
        }
    }

    @Override
    public class_437 createConfigScreen(class_437 parent) {
        return new MimicConfigScreen(parent);
    }
}
