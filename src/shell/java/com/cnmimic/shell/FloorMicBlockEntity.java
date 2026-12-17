package com.cnmimic.shell;

import net.minecraft.class_2338;
import net.minecraft.class_2487;
import net.minecraft.class_2586;
import net.minecraft.class_2596;
import net.minecraft.class_2602;
import net.minecraft.class_2622;
import net.minecraft.class_2680;

/**
 * BlockEntity for a placed Floor Microphone.
 * Syncs groupId, roundState (0=IDLE, 1=ACTIVE, 2=DONE), currentSoundKey, and lastScore (0..100 or -1).
 */
public class FloorMicBlockEntity extends class_2586 {
    public static final int STATE_IDLE = 0;
    public static final int STATE_ACTIVE = 1;
    public static final int STATE_DONE = 2;

    private int groupId = -1; // -1 = standalone mic, >= 1 = linked group
    private int roundState = STATE_IDLE;
    private String currentSoundKey = "";
    private int lastScore = -1; // -1 = no score yet, 0..100 = scored
    private String activePlayerUuid = "";

    public FloorMicBlockEntity(class_2338 pos, class_2680 state) {
        super(MimicBridge.BE_FLOOR_MIC, pos, state);
    }

    public int getGroupId() { return groupId; }
    public int getRoundState() { return roundState; }
    public String getCurrentSoundKey() { return currentSoundKey == null ? "" : currentSoundKey; }
    public int getLastScore() { return lastScore; }
    public String getActivePlayerUuid() { return activePlayerUuid == null ? "" : activePlayerUuid; }

    public void setGroupId(int gid) {
        this.groupId = gid;
        syncToClients();
    }

    public void setStateAndScore(int state, String soundKey, int score, String playerUuid) {
        this.roundState = state;
        this.currentSoundKey = (soundKey == null) ? "" : soundKey;
        this.lastScore = score;
        this.activePlayerUuid = (playerUuid == null) ? "" : playerUuid;
        syncToClients();
    }

    private void syncToClients() {
        this.method_5431();
        if (this.field_11863 != null && !this.field_11863.field_9236) {
            class_2680 st = this.method_11010();
            this.field_11863.method_8413(this.field_11867, st, st, 3);
        }
    }

    @Override
    protected void method_11007(class_2487 nbt) {
        super.method_11007(nbt);
        nbt.method_10569("GroupId", groupId);
        nbt.method_10569("RoundState", roundState);
        nbt.method_10582("SoundKey", getCurrentSoundKey());
        nbt.method_10569("LastScore", lastScore);
        nbt.method_10582("ActivePlayer", getActivePlayerUuid());
    }

    @Override
    public void method_11014(class_2487 nbt) {
        super.method_11014(nbt);
        this.groupId = nbt.method_10545("GroupId") ? nbt.method_10550("GroupId") : -1;
        this.roundState = nbt.method_10550("RoundState");
        this.currentSoundKey = nbt.method_10558("SoundKey");
        this.lastScore = nbt.method_10545("LastScore") ? nbt.method_10550("LastScore") : -1;
        this.activePlayerUuid = nbt.method_10558("ActivePlayer");
    }

    @Override
    public class_2487 method_16887() {
        return this.method_38244();
    }

    @Override
    public class_2596<class_2602> method_38235() {
        return class_2622.method_38585(this);
    }
}
