package com.cnmimic.hot;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Persistent configuration for Mimic Party ("模仿派对").
 */
public final class MimicConfig {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    public static final String GROUP_VANILLA = "vanilla";

    public int countdownSeconds = 3;         // 1..5
    public double recordBufferSeconds = 1.0; // 0.2..3.0 (added to BOTH front and back!)
    public String preferredMicName = "";     // "" = system default
    public boolean playCountdownBeeps = true;
    public List<String> enabledGroups = new ArrayList<>(List.of(GROUP_VANILLA));

    private static MimicConfig instance;

    public static synchronized MimicConfig get() {
        if (instance == null) {
            instance = load();
        }
        return instance;
    }

    public static Path getConfigDir() {
        return FabricLoader.getInstance().getConfigDir().resolve("cnmimic");
    }

    public static Path getCustomSoundsDir() {
        return getConfigDir().resolve("custom_sounds");
    }

    public static Path getConfigFile() {
        return getConfigDir().resolve("config.json");
    }

    public static MimicConfig load() {
        try {
            Files.createDirectories(getCustomSoundsDir());
            Path f = getConfigFile();
            if (Files.isRegularFile(f)) {
                String json = Files.readString(f, StandardCharsets.UTF_8);
                MimicConfig cfg = GSON.fromJson(json, MimicConfig.class);
                if (cfg != null) {
                    cfg.sanitize();
                    return cfg;
                }
            }
        } catch (Throwable ignored) {}
        MimicConfig def = new MimicConfig();
        def.sanitize();
        def.save();
        return def;
    }

    public void sanitize() {
        if (countdownSeconds < 1) countdownSeconds = 1;
        if (countdownSeconds > 5) countdownSeconds = 5;
        if (recordBufferSeconds < 0.2) recordBufferSeconds = 0.2;
        if (recordBufferSeconds > 3.0) recordBufferSeconds = 3.0;
        if (preferredMicName == null) preferredMicName = "";
        if (enabledGroups == null) enabledGroups = new ArrayList<>();
        Set<String> dedup = new LinkedHashSet<>();
        for (String g : enabledGroups) {
            if (g != null && !g.isBlank()) dedup.add(g.trim());
        }
        if (dedup.isEmpty()) dedup.add(GROUP_VANILLA);
        enabledGroups = new ArrayList<>(dedup);
    }

    public boolean isGroupEnabled(String groupId) {
        return enabledGroups != null && enabledGroups.contains(groupId);
    }

    public void toggleGroup(String groupId) {
        if (enabledGroups == null) enabledGroups = new ArrayList<>();
        if (enabledGroups.contains(groupId)) {
            if (enabledGroups.size() > 1) {
                enabledGroups.remove(groupId);
            }
        } else {
            enabledGroups.add(groupId);
        }
        save();
    }

    public void enableGroup(String groupId) {
        if (enabledGroups == null) enabledGroups = new ArrayList<>();
        if (!enabledGroups.contains(groupId)) {
            enabledGroups.add(groupId);
            save();
        }
    }

    public synchronized void save() {
        try {
            sanitize();
            Files.createDirectories(getConfigDir());
            Files.createDirectories(getCustomSoundsDir());
            Files.writeString(getConfigFile(), GSON.toJson(this), StandardCharsets.UTF_8);
        } catch (Throwable ignored) {}
    }
}
