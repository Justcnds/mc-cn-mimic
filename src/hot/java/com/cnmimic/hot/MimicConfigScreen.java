package com.cnmimic.hot;

import com.cnmimic.shell.MimicBridge;
import com.cnmimic.shell.MimicHubCompat;
import net.minecraft.class_156;
import net.minecraft.class_2561;
import net.minecraft.class_310;
import net.minecraft.class_332;
import net.minecraft.class_342;
import net.minecraft.class_437;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Custom darkroom pixel-art configuration UI for Mimic Party ("模仿派对").
 * Features:
 * - 210ms ease-out scale open animation
 * - Bidirectional master toggle with F9 Hub
 * - Draggable sliders (countdown seconds, record buffer seconds) + checkbox (countdown beeps)
 * - Microphone device selector + live mic RMS test meter
 * - Secondary sub-page: Sound Bank & Custom Sound Group manager (create group, open folder, refresh, toggle checkboxes)
 */
public class MimicConfigScreen extends class_437 {
    private final class_437 parent;
    private final long openTimeMs = System.currentTimeMillis();

    private boolean showSoundBankPage = false;
    private List<String> micDevices = new ArrayList<>();
    private List<VanillaAndCustomSoundBank.SoundGroupInfo> soundGroups = new ArrayList<>();
    private int groupScroll = 0;

    private final MicRecorder testRecorder = new MicRecorder();
    private boolean testingMic = false;

    private int draggingSlider = 0; // 1 = countdown, 2 = buffer
    private class_342 newGroupInput = null;
    private String statusToast = "";
    private long statusToastUntil = 0L;

    // Layout constants
    private int panelX, panelY, panelW, panelH;

    public MimicConfigScreen(class_437 parent) {
        super(class_2561.method_43470("模仿派对 · 配置"));
        this.parent = parent;
    }

    @Override
    protected void method_25426() {
        super.method_25426();
        soundGroups = VanillaAndCustomSoundBank.listAllGroups();
        if (micDevices.isEmpty()) {
            micDevices = new ArrayList<>(List.of(""));
            Thread t = new Thread(() -> micDevices = MicRecorder.listInputDevices(), "CnMimic-ListMics");
            t.setDaemon(true);
            t.start();
        }
        recalcLayout();
        rebuildSubPageWidgets();
    }

    private void recalcLayout() {
        panelW = Math.min(390, this.field_22789 - 32);
        panelH = Math.min(276, this.field_22790 - 32);
        panelX = (this.field_22789 - panelW) / 2;
        panelY = (this.field_22790 - panelH) / 2;
    }

    private void rebuildSubPageWidgets() {
        this.method_37067(); // clearChildren
        newGroupInput = null;
        if (showSoundBankPage) {
            int inputX = panelX + 18;
            int inputY = panelY + panelH - 58;
            int inputW = panelW - 122;
            newGroupInput = new class_342(this.field_22793, inputX, inputY, inputW, 18, class_2561.method_43470("新分组名"));
            newGroupInput.method_1880(24);
            newGroupInput.method_47404(class_2561.method_43470("输入自定义分组名..."));
            this.method_37063(newGroupInput);
        }
    }

    @Override
    public void method_25419() {
        stopMicTest();
        MimicConfig.get().save();
        class_310.method_1551().method_1507(parent);
    }

    private void stopMicTest() {
        testingMic = false;
        Thread t = new Thread(testRecorder::stopAndDiscard, "CnMimic-StopTest");
        t.setDaemon(true);
        t.start();
    }

    @Override
    public void method_25394(class_332 ctx, int mouseX, int mouseY, float delta) {
        recalcLayout();
        ctx.method_25294(0, 0, this.field_22789, this.field_22790, 0xB8090B10);

        // 210ms ease-out scale animation
        float t = Math.min(1.0f, (System.currentTimeMillis() - openTimeMs) / 210.0f);
        float ease = 1.0f - (float) Math.pow(1.0f - t, 3);
        float sc = 0.90f + 0.10f * ease;

        ctx.method_51448().method_22903();
        float cx = panelX + panelW / 2.0f;
        float cy = panelY + panelH / 2.0f;
        ctx.method_51448().method_46416(cx, cy, 0f);
        ctx.method_51448().method_22905(sc, sc, 1f);
        ctx.method_51448().method_46416(-cx, -cy, 0f);

        // Panel shell (darkroom matte obsidian + gold/cyan accent border)
        drawBorderedBox(ctx, panelX, panelY, panelW, panelH, 0xF2151922, 0xFF334055);
        // Header bar
        ctx.method_25294(panelX + 1, panelY + 1, panelX + panelW - 1, panelY + 34, 0xFF1C2330);
        ctx.method_25294(panelX + 1, panelY + 34, panelX + panelW - 1, panelY + 35, 0xFF3B8EA5);

        String title = showSoundBankPage ? "模仿派对 · 音效库与自定义分组" : "模仿派对 · 基础设置";
        ctx.method_25303(this.field_22793, title, panelX + 16, panelY + 13, 0xFFF3F6FC);

        // Top-right close / back button
        String topBtn = showSoundBankPage ? "← 返回" : "完成";
        drawPixelButton(ctx, panelX + panelW - 64, panelY + 8, 52, 18, topBtn,
                isHover(mouseX, mouseY, panelX + panelW - 64, panelY + 8, 52, 18), 0xFF283447);

        if (!showSoundBankPage) {
            renderMainPage(ctx, mouseX, mouseY);
        } else {
            renderSoundBankPage(ctx, mouseX, mouseY);
        }

        if (!statusToast.isEmpty() && System.currentTimeMillis() < statusToastUntil) {
            ctx.method_25303(this.field_22793, statusToast, panelX + 18, panelY + panelH - 18, 0xFF66EE99);
        }

        super.method_25394(ctx, mouseX, mouseY, delta);
        ctx.method_51448().method_22909();
    }

    private void renderMainPage(class_332 ctx, int mouseX, int mouseY) {
        MimicConfig cfg = MimicConfig.get();
        int x = panelX + 18;
        int w = panelW - 36;
        int y = panelY + 46;

        // 1. Mod Master Switch (synced with F9 Hub)
        boolean enabled = MimicHubCompat.isEnabled(MimicBridge.MOD_ID);
        ctx.method_25303(this.field_22793, "模组总开关（与 F9 控制台同步）", x, y + 4, 0xFFDCE4F0);
        drawPixelButton(ctx, x + w - 68, y, 68, 18, enabled ? "已启用" : "已关闭",
                isHover(mouseX, mouseY, x + w - 68, y, 68, 18), enabled ? 0xFF1F6E4A : 0xFF6B2A30);
        y += 28;

        // 2. Countdown Seconds Slider (1..5)
        ctx.method_25303(this.field_22793, "录音前倒计时：" + cfg.countdownSeconds + " 秒", x, y, 0xFFDCE4F0);
        drawSlider(ctx, x, y + 13, w, (cfg.countdownSeconds - 1) / 4.0f,
                isHover(mouseX, mouseY, x, y + 10, w, 16) || draggingSlider == 1);
        y += 34;

        // 3. Record Buffer Seconds Slider (0.2..3.0, applied to BOTH front & back!)
        String bufStr = String.format(Locale.ROOT, "%.1f", cfg.recordBufferSeconds);
        ctx.method_25303(this.field_22793, "录音前后各缓冲：±" + bufStr + " 秒（总延长 +" + String.format(Locale.ROOT, "%.1f", cfg.recordBufferSeconds * 2.0) + " 秒）", x, y, 0xFFDCE4F0);
        drawSlider(ctx, x, y + 13, w, (float) ((cfg.recordBufferSeconds - 0.2) / 2.8),
                isHover(mouseX, mouseY, x, y + 10, w, 16) || draggingSlider == 2);
        y += 34;

        // 4. Countdown Beeps Checkbox
        boolean hovBeep = isHover(mouseX, mouseY, x, y, 160, 16);
        drawCheckbox(ctx, x, y + 1, cfg.playCountdownBeeps, hovBeep);
        ctx.method_25303(this.field_22793, "播放 3-2-1 倒计时提示音", x + 20, y + 3, 0xFFDCE4F0);
        y += 26;

        // 5. Microphone Input Device Selector + Live Level Meter
        String devDisplay = (cfg.preferredMicName == null || cfg.preferredMicName.isEmpty())
                ? "系统默认麦克风" : truncate(cfg.preferredMicName, 22);
        ctx.method_25303(this.field_22793, "输入麦克风：", x, y + 4, 0xFFDCE4F0);
        drawPixelButton(ctx, x + 76, y, w - 148, 18, devDisplay,
                isHover(mouseX, mouseY, x + 76, y, w - 148, 18), 0xFF253042);
        drawPixelButton(ctx, x + w - 66, y, 66, 18, testingMic ? "停止测试" : "测试麦声",
                isHover(mouseX, mouseY, x + w - 66, y, 66, 18), testingMic ? 0xFF7D2E38 : 0xFF2B4A62);
        y += 24;

        // Live Mic Level Bar
        drawBorderedBox(ctx, x, y, w, 10, 0xFF0E1218, 0xFF2C384B);
        float lvl = testingMic ? testRecorder.getLiveLevel() : 0f;
        int fillW = (int) ((w - 4) * Math.max(0f, Math.min(1f, lvl)));
        if (fillW > 0) {
            int barCol = (lvl > 0.75f) ? 0xFFFF5555 : (lvl > 0.35f ? 0xFF55EE88 : 0xFF44BBFF);
            ctx.method_25294(x + 2, y + 2, x + 2 + fillW, y + 8, barCol);
        }
        y += 20;

        // 6. Secondary Sub-page Entry Button: Sound Bank & Custom Groups
        int enabledCnt = cfg.enabledGroups.size();
        String subLabel = "管理音效库与自定义分组（已启用 " + enabledCnt + " 组）  →";
        drawPixelButton(ctx, x, y, w, 24, subLabel,
                isHover(mouseX, mouseY, x, y, w, 24), 0xFF224658);
    }

    private void renderSoundBankPage(class_332 ctx, int mouseX, int mouseY) {
        MimicConfig cfg = MimicConfig.get();
        int x = panelX + 18;
        int w = panelW - 36;
        int listY = panelY + 44;
        int listH = panelH - 114;

        drawBorderedBox(ctx, x, listY, w, listH, 0xFF0E121A, 0xFF2A3548);

        int rowH = 22;
        int maxRows = Math.max(1, (listH - 8) / rowH);
        int maxScroll = Math.max(0, soundGroups.size() - maxRows);
        if (groupScroll > maxScroll) groupScroll = maxScroll;
        if (groupScroll < 0) groupScroll = 0;

        for (int i = 0; i < maxRows; i++) {
            int idx = groupScroll + i;
            if (idx >= soundGroups.size()) break;
            VanillaAndCustomSoundBank.SoundGroupInfo g = soundGroups.get(idx);
            int ry = listY + 4 + i * rowH;
            boolean hov = isHover(mouseX, mouseY, x + 4, ry, w - 8, rowH - 2);
            if (hov) {
                ctx.method_25294(x + 4, ry, x + w - 4, ry + rowH - 2, 0xFF1F2A3A);
            }
            boolean checked = cfg.isGroupEnabled(g.groupId);
            drawCheckbox(ctx, x + 10, ry + 4, checked, hov);
            String tag = g.isVanilla ? "§6[内置] §f" : "§b[自定义] §f";
            ctx.method_25303(this.field_22793, tag + g.displayName, x + 30, ry + 6, 0xFFEAF0FA);
            String cntStr = g.soundCount + " 条音效";
            int cw = this.field_22793.method_1727(cntStr);
            ctx.method_25303(this.field_22793, cntStr, x + w - cw - 12, ry + 6, 0xFF8FA2BD);
        }

        // Bottom controls: [New Group TextField] + [新建分组]
        int btnY = panelY + panelH - 58;
        drawPixelButton(ctx, panelX + panelW - 96, btnY, 78, 18, "+ 新建分组",
                isHover(mouseX, mouseY, panelX + panelW - 96, btnY, 78, 18), 0xFF235B44);

        // Action row: [打开音效文件夹] [刷新音效库]
        int actY = panelY + panelH - 34;
        int halfW = (w - 8) / 2;
        drawPixelButton(ctx, x, actY, halfW, 18, "打开自定义音效文件夹",
                isHover(mouseX, mouseY, x, actY, halfW, 18), 0xFF283A52);
        drawPixelButton(ctx, x + halfW + 8, actY, halfW, 18, "刷新音效库",
                isHover(mouseX, mouseY, x + halfW + 8, actY, halfW, 18), 0xFF2B4A62);
    }

    @Override
    public boolean method_25402(double mouseX, double mouseY, int button) {
        if (button != 0) return super.method_25402(mouseX, mouseY, button);
        int mx = (int) mouseX, my = (int) mouseY;

        // Top-right button
        if (isHover(mx, my, panelX + panelW - 64, panelY + 8, 52, 18)) {
            if (showSoundBankPage) {
                showSoundBankPage = false;
                rebuildSubPageWidgets();
            } else {
                method_25419();
            }
            return true;
        }

        MimicConfig cfg = MimicConfig.get();
        int x = panelX + 18;
        int w = panelW - 36;

        if (!showSoundBankPage) {
            int y = panelY + 46;
            // 1. Master switch
            if (isHover(mx, my, x + w - 68, y, 68, 18)) {
                boolean next = !MimicHubCompat.isEnabled(MimicBridge.MOD_ID);
                MimicHubCompat.setEnabled(MimicBridge.MOD_ID, next, null, true);
                return true;
            }
            y += 28;
            // 2. Countdown slider
            if (isHover(mx, my, x, y + 10, w, 16)) {
                draggingSlider = 1;
                updateSliderValue(mx, x, w);
                return true;
            }
            y += 34;
            // 3. Buffer slider
            if (isHover(mx, my, x, y + 10, w, 16)) {
                draggingSlider = 2;
                updateSliderValue(mx, x, w);
                return true;
            }
            y += 34;
            // 4. Beeps checkbox
            if (isHover(mx, my, x, y, 180, 16)) {
                cfg.playCountdownBeeps = !cfg.playCountdownBeeps;
                cfg.save();
                return true;
            }
            y += 26;
            // 5. Mic device cycle
            if (isHover(mx, my, x + 76, y, w - 148, 18)) {
                if (micDevices.isEmpty()) micDevices = MicRecorder.listInputDevices();
                int idx = micDevices.indexOf(cfg.preferredMicName);
                int nextIdx = (idx + 1) % micDevices.size();
                cfg.preferredMicName = micDevices.get(nextIdx);
                cfg.save();
                if (testingMic) {
                    testRecorder.startRecording(cfg.preferredMicName);
                }
                return true;
            }
            // Test mic toggle
            if (isHover(mx, my, x + w - 66, y, 66, 18)) {
                if (testingMic) {
                    stopMicTest();
                } else {
                    testingMic = true;
                    final String dev = cfg.preferredMicName;
                    Thread t = new Thread(() -> {
                        boolean ok = testRecorder.startRecording(dev);
                        if (!ok) {
                            testingMic = false;
                            showToast("§c未检测到可用麦克风设备");
                        }
                    }, "CnMimic-TestMicStart");
                    t.setDaemon(true);
                    t.start();
                }
                return true;
            }
            y += 44;
            // 6. Open Sound Bank sub-page
            if (isHover(mx, my, x, y, w, 24)) {
                stopMicTest();
                soundGroups = VanillaAndCustomSoundBank.listAllGroups();
                showSoundBankPage = true;
                rebuildSubPageWidgets();
                return true;
            }
        } else {
            int listY = panelY + 44;
            int listH = panelH - 114;
            int rowH = 22;
            int maxRows = Math.max(1, (listH - 8) / rowH);

            for (int i = 0; i < maxRows; i++) {
                int idx = groupScroll + i;
                if (idx >= soundGroups.size()) break;
                int ry = listY + 4 + i * rowH;
                if (isHover(mx, my, x + 4, ry, w - 8, rowH - 2)) {
                    cfg.toggleGroup(soundGroups.get(idx).groupId);
                    return true;
                }
            }

            // Create new group button
            int btnY = panelY + panelH - 58;
            if (isHover(mx, my, panelX + panelW - 96, btnY, 78, 18)) {
                if (newGroupInput != null) {
                    String name = newGroupInput.method_1882();
                    if (VanillaAndCustomSoundBank.createCustomGroup(name)) {
                        newGroupInput.method_1852("");
                        soundGroups = VanillaAndCustomSoundBank.listAllGroups();
                        showToast("已新建自定义分组，放入 .wav/.ogg 即可！");
                    } else {
                        showToast("§e请输入有效的分组名称");
                    }
                }
                return true;
            }

            int actY = panelY + panelH - 34;
            int halfW = (w - 8) / 2;
            if (isHover(mx, my, x, actY, halfW, 18)) {
                try {
                    java.nio.file.Files.createDirectories(MimicConfig.getCustomSoundsDir());
                    class_156.method_668().method_672(MimicConfig.getCustomSoundsDir().toFile());
                } catch (Throwable ignored) {}
                return true;
            }
            if (isHover(mx, my, x + halfW + 8, actY, halfW, 18)) {
                VanillaAndCustomSoundBank.clearCaches();
                soundGroups = VanillaAndCustomSoundBank.listAllGroups();
                showToast("音效库已刷新（共 " + soundGroups.size() + " 组）");
                return true;
            }
        }

        return super.method_25402(mouseX, mouseY, button);
    }

    @Override
    public boolean method_25403(double mouseX, double mouseY, int button, double dx, double dy) {
        if (draggingSlider != 0 && !showSoundBankPage) {
            updateSliderValue((int) mouseX, panelX + 18, panelW - 36);
            return true;
        }
        return super.method_25403(mouseX, mouseY, button, dx, dy);
    }

    @Override
    public boolean method_25406(double mouseX, double mouseY, int button) {
        if (draggingSlider != 0) {
            draggingSlider = 0;
            MimicConfig.get().save();
        }
        return super.method_25406(mouseX, mouseY, button);
    }

    @Override
    public boolean method_25401(double mouseX, double mouseY, double hAmount, double vAmount) {
        if (showSoundBankPage) {
            groupScroll -= (int) Math.signum(vAmount);
            return true;
        }
        return super.method_25401(mouseX, mouseY, hAmount, vAmount);
    }

    private void updateSliderValue(int mx, int x, int w) {
        float ratio = Math.max(0f, Math.min(1f, (mx - x) / (float) Math.max(1, w)));
        MimicConfig cfg = MimicConfig.get();
        if (draggingSlider == 1) {
            cfg.countdownSeconds = 1 + Math.round(ratio * 4.0f);
        } else if (draggingSlider == 2) {
            double raw = 0.2 + ratio * 2.8;
            cfg.recordBufferSeconds = Math.round(raw * 10.0) / 10.0;
        }
    }

    private void showToast(String msg) {
        this.statusToast = msg;
        this.statusToastUntil = System.currentTimeMillis() + 3000L;
    }

    // ==================== Pixel UI Helpers ====================

    private boolean isHover(int mx, int my, int x, int y, int w, int h) {
        return mx >= x && mx <= x + w && my >= y && my <= y + h;
    }

    private void drawBorderedBox(class_332 ctx, int x, int y, int w, int h, int bg, int border) {
        ctx.method_25294(x, y, x + w, y + h, bg);
        ctx.method_25294(x, y, x + w, y + 1, border);
        ctx.method_25294(x, y + h - 1, x + w, y + h, border);
        ctx.method_25294(x, y, x + 1, y + h, border);
        ctx.method_25294(x + w - 1, y, x + w, y + h, border);
    }

    private void drawPixelButton(class_332 ctx, int x, int y, int w, int h, String label, boolean hov, int baseCol) {
        int col = hov ? brighten(baseCol, 22) : baseCol;
        int border = hov ? 0xFF66D9EF : 0xFF42526B;
        drawBorderedBox(ctx, x, y, w, h, col, border);
        int tw = this.field_22793.method_1727(label);
        ctx.method_25303(this.field_22793, label, x + (w - tw) / 2, y + (h - 8) / 2, 0xFFF2F6FC);
    }

    private void drawSlider(class_332 ctx, int x, int y, int w, float ratio, boolean active) {
        ratio = Math.max(0f, Math.min(1f, ratio));
        drawBorderedBox(ctx, x, y + 2, w, 6, 0xFF0E131B, 0xFF313F54);
        int fillW = (int) ((w - 2) * ratio);
        if (fillW > 0) {
            ctx.method_25294(x + 1, y + 3, x + 1 + fillW, y + 7, 0xFF3BB5D8);
        }
        int kx = x + (int) ((w - 8) * ratio);
        drawBorderedBox(ctx, kx, y - 1, 8, 12, active ? 0xFF66E2FF : 0xFFD9E4F2, 0xFF1A2230);
    }

    private void drawCheckbox(class_332 ctx, int x, int y, boolean checked, boolean hov) {
        drawBorderedBox(ctx, x, y, 12, 12, checked ? 0xFF237A58 : 0xFF131822, hov ? 0xFF66D9EF : 0xFF465770);
        if (checked) {
            ctx.method_25294(x + 3, y + 3, x + 9, y + 9, 0xFF88FFBB);
        }
    }

    private static int brighten(int argb, int delta) {
        int a = (argb >>> 24) & 0xFF;
        int r = Math.min(255, ((argb >>> 16) & 0xFF) + delta);
        int g = Math.min(255, ((argb >>> 8) & 0xFF) + delta);
        int b = Math.min(255, (argb & 0xFF) + delta);
        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    private static String truncate(String s, int max) {
        if (s == null) return "";
        return (s.length() <= max) ? s : (s.substring(0, max - 1) + "…");
    }
}
