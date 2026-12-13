package com.jumpresetpredict;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.sound.PositionedSoundInstance;
import net.minecraft.sound.SoundEvents;

public final class JrHud {
    private JrHud() {}

    public static final int W = 96, LABEL_H = 14, BAR_H = 4, TEXT_H = 9;
    public static final int DEBUG_LINES = 5;

    /** Данные для режима предпросмотра в редакторе. */
    public record Preview(JrState state, float progress, double confidence) {}

    private static int shownColor = JrState.NO_TARGET.rgb;
    private static JrState prevState = JrState.NO_TARGET;

    public static int contentH() {
        JrConfig c = JrConfig.INSTANCE;
        int h = LABEL_H;
        if (c.showTimingBar) h += 2 + BAR_H;
        if (c.showConfidence) h += 2 + TEXT_H;
        if (c.debug) h += 2 + TEXT_H * DEBUG_LINES;
        return h;
    }

    public static int pixelW() { return Math.round(W * JrConfig.INSTANCE.scale); }
    public static int pixelH() { return Math.round(contentH() * JrConfig.INSTANCE.scale); }
    public static int originX(int screenW) { return screenW / 2 + Math.round(JrConfig.INSTANCE.offsetX) - pixelW() / 2; }
    public static int originY(int screenH) { return screenH / 2 + Math.round(JrConfig.INSTANCE.offsetY); }

    public static void render(DrawContext ctx, float deltaTicks, Preview pv) {
        JrConfig cfg = JrConfig.INSTANCE;
        MinecraftClient mc = MinecraftClient.getInstance();
        if (pv == null && (!cfg.enabled || mc.player == null)) return;

        long now = System.nanoTime();
        JrState st;
        float progress, zone;
        double conf;
        if (pv != null) {
            st = pv.state();
            progress = pv.progress();
            zone = 0.75f;
            conf = pv.confidence();
        } else {
            JrTracker.evaluate(now);
            st = JrTracker.state;
            progress = JrTracker.progress;
            zone = JrTracker.zoneStart;
            conf = JrTracker.confidence;
            if (st == JrState.JUMP_NOW && prevState != JrState.JUMP_NOW && cfg.sound) playSound(mc);
            prevState = st;
        }

        // плавная смена цвета
        float k = 1f - (float) Math.exp(-deltaTicks * 0.05 * 18.0);
        shownColor = lerpColor(shownColor, st.rgb, k);
        int col = shownColor;
        float pulse = st == JrState.JUMP_NOW ? 0.75f + 0.25f * (float) Math.sin(now / 90_000_000.0) : 1f;

        TextRenderer tr = mc.textRenderer;
        ctx.getMatrices().pushMatrix();
        ctx.getMatrices().translate(originX(ctx.getScaledWindowWidth()), originY(ctx.getScaledWindowHeight()));
        ctx.getMatrices().scale(cfg.scale, cfg.scale);

        // подпись
        if (st == JrState.JUMP_NOW) ctx.fill(-2, -2, W + 2, LABEL_H + 2, argb(0.28f * pulse, col));
        ctx.fill(0, 0, W, LABEL_H, argb(0.6f, 0x000000));
        int border = argb(0.9f * pulse, col);
        ctx.fill(0, 0, W, 1, border);
        ctx.fill(0, LABEL_H - 1, W, LABEL_H, border);
        ctx.fill(0, 0, 1, LABEL_H, border);
        ctx.fill(W - 1, 0, W, LABEL_H, border);
        int tw = tr.getWidth(st.label);
        ctx.drawText(tr, st.label, (W - tw) / 2, (LABEL_H - 8) / 2 + 1, argb(pulse, col), true);

        int y = LABEL_H;
        if (cfg.showTimingBar) {
            y += 2;
            ctx.fill(0, y, W, y + BAR_H, argb(0.55f, 0x000000));
            int zx = Math.round(Math.max(0f, Math.min(1f, zone)) * W);
            ctx.fill(zx, y, W, y + BAR_H, argb(0.35f, JrState.JUMP_NOW.rgb));
            int fill = Math.round(Math.max(0f, Math.min(1f, progress)) * W);
            ctx.fill(0, y, fill, y + BAR_H, argb(0.95f, col));
            ctx.fill(zx, y - 1, zx + 1, y + BAR_H + 1, argb(0.8f, 0xFFFFFF));
            y += BAR_H;
        }
        if (cfg.showConfidence) {
            y += 2;
            String s;
            if (st == JrState.NO_TARGET) s = "CONF --";
            else s = "CONF " + Math.round(conf * 100) + "%" + (conf < 0.4 ? " (est.)" : "");
            int cw = tr.getWidth(s);
            ctx.drawText(tr, s, (W - cw) / 2, y, argb(0.85f, 0xCCCCCC), true);
            y += TEXT_H - 2;
        }
        if (cfg.debug) {
            y += 2;
            String[] lines = pv != null
                    ? new String[]{"hit  --", "swing --", "dist --", "ping --", "hits 0  ok 0  miss 0"}
                    : JrTracker.debugLines();
            for (String l : lines) {
                ctx.drawText(tr, l, 0, y, argb(0.8f, 0xBBBBBB), true);
                y += TEXT_H;
            }
        }
        ctx.getMatrices().popMatrix();
    }

    private static void playSound(MinecraftClient mc) {
        try {
            mc.getSoundManager().play(PositionedSoundInstance.master(SoundEvents.BLOCK_NOTE_BLOCK_PLING, 1.7f, 0.6f));
        } catch (Exception ignored) {}
    }

    private static int lerpColor(int a, int b, float t) {
        int r = (int) (((a >> 16) & 0xFF) + (((b >> 16) & 0xFF) - ((a >> 16) & 0xFF)) * t);
        int g = (int) (((a >> 8) & 0xFF) + (((b >> 8) & 0xFF) - ((a >> 8) & 0xFF)) * t);
        int bl = (int) ((a & 0xFF) + ((b & 0xFF) - (a & 0xFF)) * t);
        return (r << 16) | (g << 8) | bl;
    }

    private static int argb(float a, int rgb) {
        int ai = Math.max(0, Math.min(255, Math.round(a * 255f)));
        return (ai << 24) | (rgb & 0xFFFFFF);
    }
}
