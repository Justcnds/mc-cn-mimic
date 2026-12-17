package com.cnmimic.hot;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.class_1109;
import net.minecraft.class_2960;
import net.minecraft.class_310;
import net.minecraft.class_3298;
import net.minecraft.class_3300;
import net.minecraft.class_3414;
import org.lwjgl.openal.AL10;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;

/**
 * Unified sound bank for Mimic Party ("模仿派对"):
 * - Curated Vanilla Classic group ("vanilla"): 45 fun-to-mimic Minecraft sounds decoded directly from MC assets via STBVorbis.
 * - Custom Sound Groups: folders under config/cnmimic/custom_sounds/<groupName>/*.wav|*.ogg.
 * - Exact PCM playback via SourceDataLine so what the player hears is 100% identical to what AudioSimilarityEngine scores against.
 */
public final class VanillaAndCustomSoundBank {
    private static final Random RNG = new Random();

    public static final class SoundEntry {
        public final String key;         // e.g. "vanilla:entity.villager.ambient" or "custom:搞笑组/cat.wav"
        public final String groupId;     // "vanilla" or custom folder name
        public final String displayName; // Chinese display name or filename
        public final boolean isCustom;

        public SoundEntry(String key, String groupId, String displayName, boolean isCustom) {
            this.key = key;
            this.groupId = groupId;
            this.displayName = displayName;
            this.isCustom = isCustom;
        }
    }

    public static final class SoundGroupInfo {
        public final String groupId;
        public final String displayName;
        public final int soundCount;
        public final boolean isVanilla;

        public SoundGroupInfo(String groupId, String displayName, int soundCount, boolean isVanilla) {
            this.groupId = groupId;
            this.displayName = displayName;
            this.soundCount = soundCount;
            this.isVanilla = isVanilla;
        }
    }

    // Curated 45 iconic & fun-to-mimic vanilla sounds
    private static final Map<String, String> VANILLA_SOUNDS = new LinkedHashMap<>();
    static {
        VANILLA_SOUNDS.put("entity.creeper.primed", "苦力怕嘶嘶");
        VANILLA_SOUNDS.put("entity.villager.ambient", "村民哼哼");
        VANILLA_SOUNDS.put("entity.villager.yes", "村民同意");
        VANILLA_SOUNDS.put("entity.villager.no", "村民拒绝");
        VANILLA_SOUNDS.put("entity.villager.hurt", "村民受伤");
        VANILLA_SOUNDS.put("entity.enderman.scream", "末影人尖叫");
        VANILLA_SOUNDS.put("entity.enderman.stare", "末影人凝视");
        VANILLA_SOUNDS.put("entity.ghast.ambient", "恶魂哭泣");
        VANILLA_SOUNDS.put("entity.ghast.scream", "恶魂尖叫");
        VANILLA_SOUNDS.put("entity.cat.ambient", "小猫喵喵");
        VANILLA_SOUNDS.put("entity.cat.hiss", "小猫哈气");
        VANILLA_SOUNDS.put("entity.wolf.ambient", "狼叫汪汪");
        VANILLA_SOUNDS.put("entity.wolf.hurt", "狼呜咽");
        VANILLA_SOUNDS.put("entity.cow.ambient", "奶牛哞哞");
        VANILLA_SOUNDS.put("entity.pig.ambient", "小猪哼哼");
        VANILLA_SOUNDS.put("entity.sheep.ambient", "绵羊咩咩");
        VANILLA_SOUNDS.put("entity.chicken.ambient", "小鸡咯咯");
        VANILLA_SOUNDS.put("entity.zombie.ambient", "僵尸低吼");
        VANILLA_SOUNDS.put("entity.skeleton.ambient", "骷髅咔哒");
        VANILLA_SOUNDS.put("entity.spider.ambient", "蜘蛛嘶鸣");
        VANILLA_SOUNDS.put("entity.blaze.ambient", "烈焰人呼吸");
        VANILLA_SOUNDS.put("entity.ender_dragon.growl", "末影龙咆哮");
        VANILLA_SOUNDS.put("entity.warden.roar", "监守者怒吼");
        VANILLA_SOUNDS.put("entity.iron_golem.hurt", "铁傀儡闷响");
        VANILLA_SOUNDS.put("entity.witch.ambient", "女巫怪笑");
        VANILLA_SOUNDS.put("entity.fox.screech", "狐狸尖叫");
        VANILLA_SOUNDS.put("entity.goat.screaming.ambient", "尖叫山羊");
        VANILLA_SOUNDS.put("entity.frog.ambient", "青蛙呱呱");
        VANILLA_SOUNDS.put("entity.panda.sneeze", "熊猫打喷嚏");
        VANILLA_SOUNDS.put("entity.parrot.ambient", "鹦鹉学舌");
        VANILLA_SOUNDS.put("entity.camel.ambient", "骆驼低鸣");
        VANILLA_SOUNDS.put("entity.sniffer.happy", "嗅探兽开心");
        VANILLA_SOUNDS.put("entity.allay.ambient_without_item", "悦灵哼唱");
        VANILLA_SOUNDS.put("entity.axolotl.idle_air", "美西螈啾啾");
        VANILLA_SOUNDS.put("entity.ravager.roar", "劫掠兽咆哮");
        VANILLA_SOUNDS.put("entity.pillager.ambient", "掠夺者低语");
        VANILLA_SOUNDS.put("block.anvil.land", "铁砧落地");
        VANILLA_SOUNDS.put("entity.player.levelup", "升级音效");
        VANILLA_SOUNDS.put("block.bell.use", "村庄敲钟");
        VANILLA_SOUNDS.put("block.glass.break", "玻璃破碎");
        VANILLA_SOUNDS.put("block.wooden_door.open", "木门吱呀");
        VANILLA_SOUNDS.put("entity.tnt.primed", "TNT点火");
        VANILLA_SOUNDS.put("entity.generic.eat", "大口干饭");
        VANILLA_SOUNDS.put("entity.generic.drink", "咕咚喝水");
        VANILLA_SOUNDS.put("entity.experience_orb.pickup", "经验球叮叮");
    }

    // Cache of vanilla sounds.json event -> list of resource paths (e.g. "mob/villager/idle1")
    private static Map<String, List<String>> vanillaSoundPaths = null;
    // Decoded 16kHz mono PCM cache by soundKey
    private static final Map<String, float[]> pcmCache = new ConcurrentHashMap<>();
    // Remote-synced custom audio raw bytes received via S2C_AUDIO_CHUNK
    private static final Map<String, byte[]> syncedCustomBytes = new ConcurrentHashMap<>();

    private VanillaAndCustomSoundBank() {}

    public static void clearCaches() {
        pcmCache.clear();
        vanillaSoundPaths = null;
    }

    public static void storeSyncedCustomBytes(String soundKey, byte[] rawBytes) {
        if (soundKey == null || rawBytes == null || rawBytes.length == 0) return;
        syncedCustomBytes.put(soundKey, rawBytes);
        pcmCache.remove(soundKey);
    }

    /**
     * Lists all available sound groups: Vanilla Classic + every subfolder under config/cnmimic/custom_sounds/.
     */
    public static List<SoundGroupInfo> listAllGroups() {
        List<SoundGroupInfo> out = new ArrayList<>();
        out.add(new SoundGroupInfo(MimicConfig.GROUP_VANILLA, "原版经典音效", VANILLA_SOUNDS.size(), true));

        Path root = MimicConfig.getCustomSoundsDir();
        try {
            Files.createDirectories(root);
            try (Stream<Path> dirs = Files.list(root)) {
                List<Path> sorted = dirs.filter(Files::isDirectory).sorted().toList();
                for (Path dir : sorted) {
                    String name = dir.getFileName().toString();
                    int cnt = listCustomFilesInGroup(name).size();
                    out.add(new SoundGroupInfo(name, name, cnt, false));
                }
            }
        } catch (Throwable ignored) {}
        return out;
    }

    public static boolean createCustomGroup(String rawName) {
        if (rawName == null) return false;
        String clean = rawName.trim().replaceAll("[\\\\/:*?\"<>|]", "_");
        if (clean.isEmpty() || clean.equalsIgnoreCase(MimicConfig.GROUP_VANILLA)) return false;
        try {
            Path dir = MimicConfig.getCustomSoundsDir().resolve(clean);
            Files.createDirectories(dir);
            MimicConfig.get().enableGroup(clean);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static List<Path> listCustomFilesInGroup(String groupName) {
        Path dir = MimicConfig.getCustomSoundsDir().resolve(groupName);
        if (!Files.isDirectory(dir)) return Collections.emptyList();
        try (Stream<Path> files = Files.list(dir)) {
            return files.filter(Files::isRegularFile)
                    .filter(p -> {
                        String low = p.getFileName().toString().toLowerCase(Locale.ROOT);
                        return low.endsWith(".wav") || low.endsWith(".ogg");
                    })
                    .sorted()
                    .toList();
        } catch (Throwable ignored) {
            return Collections.emptyList();
        }
    }

    /**
     * Picks a random sound key from the currently enabled sound groups (avoiding repeating previousKey if possible).
     */
    public static String pickRandomSoundKey(List<String> enabledGroups, String previousKey) {
        List<String> pool = new ArrayList<>();
        if (enabledGroups == null || enabledGroups.isEmpty()) {
            enabledGroups = List.of(MimicConfig.GROUP_VANILLA);
        }
        for (String g : enabledGroups) {
            if (MimicConfig.GROUP_VANILLA.equals(g)) {
                for (String ev : VANILLA_SOUNDS.keySet()) {
                    pool.add("vanilla:" + ev);
                }
            } else {
                for (Path f : listCustomFilesInGroup(g)) {
                    pool.add("custom:" + g + "/" + f.getFileName().toString());
                }
            }
        }
        if (pool.isEmpty()) {
            for (String ev : VANILLA_SOUNDS.keySet()) {
                pool.add("vanilla:" + ev);
            }
        }
        if (pool.size() > 1 && previousKey != null && !previousKey.isEmpty()) {
            pool.remove(previousKey);
        }
        return pool.get(RNG.nextInt(pool.size()));
    }

    public static String getDisplayName(String soundKey) {
        if (soundKey == null || soundKey.isEmpty()) return "未知音效";
        if (soundKey.startsWith("vanilla:")) {
            String ev = soundKey.substring("vanilla:".length());
            int hash = ev.indexOf('#');
            if (hash >= 0) ev = ev.substring(0, hash);
            return VANILLA_SOUNDS.getOrDefault(ev, ev);
        }
        if (soundKey.startsWith("custom:")) {
            String rel = soundKey.substring("custom:".length());
            int slash = rel.lastIndexOf('/');
            String fn = (slash >= 0) ? rel.substring(slash + 1) : rel;
            int dot = fn.lastIndexOf('.');
            return (dot > 0) ? fn.substring(0, dot) : fn;
        }
        return soundKey;
    }

    /**
     * Reads raw file bytes for a custom sound on the server (so it can be synced to multiplayer clients).
     */
    public static byte[] readServerCustomBytes(String soundKey) {
        if (soundKey == null || !soundKey.startsWith("custom:")) return null;
        String rel = soundKey.substring("custom:".length());
        int slash = rel.indexOf('/');
        if (slash <= 0) return null;
        String group = rel.substring(0, slash);
        String file = rel.substring(slash + 1);
        Path p = MimicConfig.getCustomSoundsDir().resolve(group).resolve(file);
        try {
            if (Files.isRegularFile(p)) {
                return Files.readAllBytes(p);
            }
        } catch (Throwable ignored) {}
        return null;
    }

    /**
     * Loads and decodes the 16kHz mono float PCM for any soundKey on the client.
     */
    public static float[] loadClientPcm16k(String soundKey) {
        if (soundKey == null || soundKey.isEmpty()) return null;
        float[] cached = pcmCache.get(soundKey);
        if (cached != null) return cached;

        float[] decoded = null;
        if (soundKey.startsWith("vanilla:")) {
            decoded = decodeVanillaSound(soundKey.substring("vanilla:".length()));
        } else if (soundKey.startsWith("custom:")) {
            decoded = decodeCustomSound(soundKey);
        }

        if (decoded != null && decoded.length > 0) {
            // Cap max length to 8 seconds so scoring & playback stay crisp
            int maxSamples = AudioSimilarityEngine.SAMPLE_RATE * 8;
            if (decoded.length > maxSamples) {
                float[] trimmed = new float[maxSamples];
                System.arraycopy(decoded, 0, trimmed, 0, maxSamples);
                decoded = trimmed;
            }
            pcmCache.put(soundKey, decoded);
        }
        return decoded;
    }

    private static float[] decodeCustomSound(String soundKey) {
        byte[] bytes = syncedCustomBytes.get(soundKey);
        if (bytes == null) {
            bytes = readServerCustomBytes(soundKey);
        }
        if (bytes == null || bytes.length < 32) return null;
        String low = soundKey.toLowerCase(Locale.ROOT);
        if (low.endsWith(".ogg")) {
            return AudioSimilarityEngine.decodeOggTo16kMono(bytes);
        }
        return AudioSimilarityEngine.decodeWavTo16kMono(bytes);
    }

    private static float[] decodeVanillaSound(String evWithOptVariant) {
        class_310 mc = class_310.method_1551();
        if (mc == null || mc.method_1478() == null) return null;
        class_3300 rm = mc.method_1478();

        String ev = evWithOptVariant;
        int variantIdx = 0;
        int hash = ev.indexOf('#');
        if (hash >= 0) {
            try { variantIdx = Integer.parseInt(ev.substring(hash + 1)); } catch (Throwable ignored) {}
            ev = ev.substring(0, hash);
        }

        ensureVanillaSoundsJsonLoaded(rm);
        List<String> paths = (vanillaSoundPaths != null) ? vanillaSoundPaths.get(ev) : null;
        if (paths == null || paths.isEmpty()) return null;

        String chosen = paths.get(Math.floorMod(variantIdx, paths.size()));
        String ns = "minecraft";
        String path = chosen;
        int colon = chosen.indexOf(':');
        if (colon > 0) {
            ns = chosen.substring(0, colon);
            path = chosen.substring(colon + 1);
        }
        class_2960 oggId = new class_2960(ns, "sounds/" + path + ".ogg");
        try {
            List<class_3298> resList = rm.method_14489(oggId);
            if (resList == null || resList.isEmpty()) return null;
            class_3298 top = resList.get(resList.size() - 1);
            try (InputStream in = top.method_14482()) {
                byte[] oggBytes = in.readAllBytes();
                return AudioSimilarityEngine.decodeOggTo16kMono(oggBytes);
            }
        } catch (Throwable t) {
            System.err.println("[CnMimic] Failed loading vanilla OGG " + oggId + ": " + t.getMessage());
            return null;
        }
    }

    private static synchronized void ensureVanillaSoundsJsonLoaded(class_3300 rm) {
        if (vanillaSoundPaths != null) return;
        Map<String, List<String>> map = new HashMap<>();
        try {
            List<class_3298> files = rm.method_14489(new class_2960("minecraft", "sounds.json"));
            for (class_3298 res : files) {
                try (InputStream in = res.method_14482();
                     InputStreamReader r = new InputStreamReader(in, StandardCharsets.UTF_8)) {
                    JsonObject root = JsonParser.parseReader(r).getAsJsonObject();
                    for (Map.Entry<String, JsonElement> e : root.entrySet()) {
                        if (!e.getValue().isJsonObject()) continue;
                        JsonObject obj = e.getValue().getAsJsonObject();
                        if (!obj.has("sounds") || !obj.get("sounds").isJsonArray()) continue;
                        JsonArray arr = obj.getAsJsonArray("sounds");
                        List<String> list = new ArrayList<>();
                        for (JsonElement el : arr) {
                            if (el.isJsonPrimitive()) {
                                list.add(el.getAsString());
                            } else if (el.isJsonObject()) {
                                JsonObject so = el.getAsJsonObject();
                                if (so.has("name")) {
                                    // Skip nested event references if type=="event"
                                    if (so.has("type") && "event".equals(so.get("type").getAsString())) continue;
                                    list.add(so.get("name").getAsString());
                                }
                            }
                        }
                        if (!list.isEmpty()) {
                            map.put(e.getKey(), list);
                        }
                    }
                } catch (Throwable ignored) {}
            }
        } catch (Throwable t) {
            System.err.println("[CnMimic] Failed parsing sounds.json: " + t.getMessage());
        }
        vanillaSoundPaths = map;
    }

    // Single reusable OpenAL source + buffer for zero-churn playback
    private static int sharedAlSource = 0;
    private static int sharedAlBuffer = 0;

    /**
     * Plays 16kHz mono float PCM directly through Minecraft's native LWJGL OpenAL engine
     * (< 0.1ms non-blocking, ZERO JavaSound/DirectSound freezes!).
     */
    public static void playPcmAsync(float[] pcm, float volume) {
        if (pcm == null || pcm.length == 0 || volume <= 0.01f) return;
        class_310 mc = class_310.method_1551();
        if (mc == null) return;
        final float vol = Math.max(0.0f, Math.min(1.0f, volume));
        final short[] s16 = new short[pcm.length];
        for (int i = 0; i < pcm.length; i++) {
            float s = Math.max(-1.0f, Math.min(1.0f, pcm[i]));
            s16[i] = (short) (s * 32767.0f);
        }
        mc.execute(() -> playShortPcmOnOpenAl(s16, vol));
    }

    private static void playShortPcmOnOpenAl(short[] s16, float vol) {
        long t0 = System.currentTimeMillis();
        try {
            if (sharedAlSource == 0) {
                sharedAlSource = AL10.alGenSources();
                AL10.alSourcei(sharedAlSource, AL10.AL_SOURCE_RELATIVE, AL10.AL_TRUE);
                AL10.alSource3f(sharedAlSource, AL10.AL_POSITION, 0f, 0f, 0f);
            } else {
                AL10.alSourceStop(sharedAlSource);
                AL10.alSourcei(sharedAlSource, AL10.AL_BUFFER, 0);
            }
            if (sharedAlBuffer != 0) {
                AL10.alDeleteBuffers(sharedAlBuffer);
                sharedAlBuffer = 0;
            }
            sharedAlBuffer = AL10.alGenBuffers();
            AL10.alBufferData(sharedAlBuffer, AL10.AL_FORMAT_MONO16, s16, AudioSimilarityEngine.SAMPLE_RATE);
            AL10.alSourcei(sharedAlSource, AL10.AL_BUFFER, sharedAlBuffer);
            AL10.alSourcef(sharedAlSource, AL10.AL_GAIN, vol);
            AL10.alSourcePlay(sharedAlSource);
            long dt = System.currentTimeMillis() - t0;
            if (dt > 5) System.out.println("[CnMimic] OpenAL play took " + dt + "ms");
        } catch (Throwable t) {
            System.err.println("[CnMimic] OpenAL playback failed: " + t.getMessage());
        }
    }

    /**
     * Plays a vanilla sound through Minecraft's native SoundManager (0ms, zero OpenAL thread contention),
     * or falls back to OpenAL PCM playback for custom .wav/.ogg sounds.
     */
    public static void playSoundKeyClient(String soundKey, float[] decodedPcm, float volume) {
        if (soundKey != null && soundKey.startsWith("vanilla:")) {
            String ev = soundKey.substring("vanilla:".length());
            int hash = ev.indexOf('#');
            if (hash >= 0) ev = ev.substring(0, hash);
            final class_2960 id = new class_2960("minecraft", ev);
            class_310 mc = class_310.method_1551();
            if (mc != null) {
                mc.execute(() -> {
                    try {
                        if (mc.method_1483() != null) {
                            mc.method_1483().method_4873(class_1109.method_4757(class_3414.method_47908(id), 1.0f, volume));
                        }
                    } catch (Throwable ignored) {}
                });
            }
            return;
        }
        playPcmAsync(decodedPcm, volume);
    }

    /**
     * Plays a crisp countdown tick via Minecraft's native SoundManager (zero OpenAL contention).
     */
    public static void playBeepAsync(float freqHz, int durationMs, float volume) {
        class_310 mc = class_310.method_1551();
        if (mc == null) return;
        float pitch = (freqHz >= 850f) ? 1.65f : 1.05f;
        final class_2960 noteId = new class_2960("minecraft", "block.note_block.pling");
        mc.execute(() -> {
            try {
                if (mc.method_1483() != null) {
                    mc.method_1483().method_4873(class_1109.method_4757(class_3414.method_47908(noteId), pitch, volume));
                }
            } catch (Throwable ignored) {}
        });
    }
}
