package com.jumpresetpredict;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.AbstractClientPlayerEntity;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.network.PlayerListEntry;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

import java.util.UUID;

/**
 * Анализ PvP и прогноз момента Jump Reset.
 *
 * Только читает состояние игры. Ничего не нажимает, не шлёт пакетов, не трогает knockback.
 *
 * Идея прогноза: клиент не знает будущее, поэтому момент следующего попадания оценивается
 * по ритму противника:
 *   1) интервалы между его взмахами рукой (swing) рядом с нами и между ударами, которые мы получили;
 *   2) невосприимчивость после удара (~10 тиков = 500 мс): следующий удар не раньше этого;
 *   3) дистанция/скорость сближения: если противник ещё вне досягаемости, окно сдвигается.
 * Оценки сглаживаются экспоненциально, разброс (jitter) превращается в уровень уверенности.
 */
public final class JrTracker {
    private JrTracker() {}

    private static final long MS = 1_000_000L;
    private static final long IFRAMES = 500 * MS;
    private static final double REACH = 3.0;
    private static final double MAX_RANGE = 8.0;
    public static final double READY_LEAD_MS = 250;
    public static final double BAR_HORIZON_MS = 600;

    // цель
    private static UUID targetId;
    private static UUID historyOwner;
    private static long lastTargetSeen;
    private static double prevDist = -1;
    private static double dist, closing;
    private static boolean inReach, facing;

    // история ударов по нам
    private static long lastHit, hitEma;
    private static double hitDev;
    private static int hitSamples;
    private static boolean lastHitOnGround, heldAtHit;
    private static int prevHurt;

    // история взмахов противника
    private static long lastSwing, swingEma;
    private static double swingDev;
    private static int swingSamples;
    private static boolean prevSwinging;
    private static int prevSwingTicks;

    // прогноз
    private static boolean hasPrediction;
    private static long signalNs;
    private static double halfWindowMs;
    public static double confidence;
    private static int ping;
    private static long leadNs;

    // ввод игрока
    private static boolean jumpDown, prevJumpDown;
    private static long lastJumpPress;

    // оценка результата
    private static boolean evalPending;
    private static long missedUntil;
    private static int hits, okCount, missCount;

    // вывод для HUD
    public static JrState state = JrState.NO_TARGET;
    public static float progress;
    public static float zoneStart;
    private static double dMs;

    // ---------------------------------------------------------------- tick

    public static void tick(MinecraftClient mc) {
        JrConfig cfg = JrConfig.INSTANCE;
        ClientPlayerEntity me = mc.player;
        if (!cfg.enabled || me == null || mc.world == null) {
            fullReset();
            return;
        }
        long now = System.nanoTime();
        pollInput(mc);

        int hurt = me.hurtTime;
        boolean hurtRise = hurt > prevHurt;
        prevHurt = hurt;

        updatePing(mc, me);
        AbstractClientPlayerEntity t = pickTarget(mc, me, now);

        if (t == null) {
            prevDist = -1;
            prevSwinging = false;
            hasPrediction = false;
            if (lastTargetSeen != 0 && now - lastTargetSeen > 3000 * MS) resetHistory();
            evaluatePending(now);
            return;
        }
        lastTargetSeen = now;

        // геометрия: расстояние от глаз противника до ближайшей точки нашего хитбокса
        Vec3d eye = t.getEyePos();
        Box box = me.getBoundingBox();
        Vec3d nearest = new Vec3d(
                MathHelper.clamp(eye.x, box.minX, box.maxX),
                MathHelper.clamp(eye.y, box.minY, box.maxY),
                MathHelper.clamp(eye.z, box.minZ, box.maxZ));
        dist = eye.distanceTo(nearest);
        double raw = prevDist >= 0 ? prevDist - dist : 0;
        closing = closing * 0.6 + raw * 0.4; // блоков/тик, >0 — сближаются
        prevDist = dist;
        inReach = dist <= REACH + 0.4;

        Vec3d toMe = me.getPos().add(0, me.getHeight() * 0.5, 0).subtract(eye);
        double len = toMe.length();
        facing = len > 1e-4 && t.getRotationVec(1.0f).dotProduct(toMe.multiply(1.0 / len)) > 0.6;

        // взмахи противника
        boolean sw = t.handSwinging;
        int st = t.handSwingTicks;
        boolean newSwing = sw && (!prevSwinging || st < prevSwingTicks);
        prevSwinging = sw;
        prevSwingTicks = st;
        if (newSwing && dist <= 5.0 && facing) onSwing(now);

        // удар по нам (только если противник только что взмахнул — отсекаем падение/огонь)
        if (hurtRise && dist <= 6.5 && lastSwing != 0 && now - lastSwing < 350 * MS) onHit(now, me);

        // устаревшая статистика ударов — начинаем ритм заново
        if (lastHit != 0 && now - lastHit > 4000 * MS && hitSamples > 0) {
            hitSamples = 0;
            hitEma = 0;
            hitDev = 0;
        }
        if (lastSwing != 0 && now - lastSwing > 2500 * MS && swingSamples > 0) {
            swingSamples = 0;
            swingEma = 0;
            swingDev = 0;
        }

        evaluatePending(now);
        predict(now);
    }

    // ---------------------------------------------------------------- события

    private static double alpha() {
        return MathHelper.clamp(0.3 * JrConfig.INSTANCE.sensitivity, 0.1, 0.8);
    }

    private static void onSwing(long now) {
        if (lastSwing != 0) {
            long iv = now - lastSwing;
            if (iv > 60 * MS && iv < 1500 * MS) {
                if (swingSamples == 0) {
                    swingEma = iv;
                    swingDev = 40 * MS;
                } else {
                    double a = alpha();
                    swingDev = (1 - a) * swingDev + a * Math.abs(iv - swingEma);
                    swingEma = (long) ((1 - a) * swingEma + a * iv);
                }
                swingSamples++;
            }
        }
        lastSwing = now;
    }

    private static void onHit(long now, ClientPlayerEntity me) {
        if (lastHit != 0) {
            long iv = now - lastHit;
            if (iv < 2500 * MS) {
                if (hitSamples == 0) {
                    hitEma = iv;
                    hitDev = 60 * MS;
                } else {
                    double a = alpha();
                    hitDev = (1 - a) * hitDev + a * Math.abs(iv - hitEma);
                    hitEma = (long) ((1 - a) * hitEma + a * iv);
                }
                hitSamples++;
            }
        }
        lastHit = now;
        lastHitOnGround = me.isOnGround();
        heldAtHit = jumpDown;
        evalPending = true;
        hits++;
    }

    private static void evaluatePending(long now) {
        if (!evalPending || now < lastHit + 120 * MS) return;
        evalPending = false;
        if (!lastHitOnGround) return; // в воздухе Jump Reset не применим
        if (jumpedForLastHit()) {
            okCount++;
        } else {
            missCount++;
            missedUntil = now + 900 * MS;
        }
    }

    private static boolean jumpedForLastHit() {
        return heldAtHit || lastJumpPress >= lastHit - 250 * MS;
    }

    // ---------------------------------------------------------------- прогноз

    private static void predict(long now) {
        boolean swingValid = swingSamples >= 2 && swingEma > 60 * MS && now - lastSwing < 2500 * MS;
        boolean hitValid = hitSamples >= 1;
        if (!swingValid && !hitValid) {
            hasPrediction = false;
            confidence = 0;
            return;
        }

        long earliest = lastHit == 0 ? now : Math.max(now, lastHit + IFRAMES);

        long s = 0, h = 0;
        if (swingValid) {
            s = lastSwing;
            if (s < earliest) {
                long k = (earliest - s + swingEma - 1) / swingEma;
                s += k * swingEma;
            }
        }
        if (hitValid) {
            h = lastHit + hitEma;
            int guard = 0;
            while (h < now && guard++ < 8) h += hitEma;
            h = Math.max(h, earliest);
        }

        long t;
        boolean agree = false;
        if (swingValid && hitValid) {
            if (Math.abs(s - h) < Math.max(120 * MS, (long) swingDev)) {
                t = (s + h) / 2;
                agree = true;
            } else {
                t = s;
            }
        } else {
            t = swingValid ? s : h;
        }

        // противник ещё далеко: удар не раньше, чем он подойдёт на досягаемость
        if (!inReach && closing > 0.01) {
            double ticks = (dist - (REACH + 0.4)) / closing;
            t = Math.max(t, now + (long) (Math.min(ticks, 40) * 50 * MS));
        }

        // уверенность
        double c = 0.15 + 0.12 * Math.min(hitSamples, 4) + 0.08 * Math.min(swingSamples, 4);
        double jitter;
        double rel;
        if (swingValid) {
            jitter = swingDev;
            rel = swingDev / (double) swingEma;
        } else {
            jitter = hitDev;
            rel = hitDev / (double) hitEma;
        }
        c -= Math.min(0.4, rel * 1.2);
        if (agree) c += 0.1;
        if (!inReach) c *= (closing > 0.01 ? 0.7 : 0.4);
        if (!facing) c *= 0.7;
        confidence = MathHelper.clamp(c, 0.05, 0.97);

        halfWindowMs = Math.max(JrConfig.INSTANCE.windowMs / 2.0, Math.min(150.0, jitter / MS * 0.8));
        leadNs = (long) (ping / 2.0 * (JrConfig.INSTANCE.pingCompensation / 100.0) * MS);
        signalNs = t - leadNs;
        hasPrediction = true;
    }

    // ---------------------------------------------------------------- состояние для HUD (каждый кадр)

    public static void evaluate(long now) {
        pollInputFrame();
        if (targetId == null) {
            state = JrState.NO_TARGET;
            progress = 0;
            return;
        }
        if (now < missedUntil) {
            state = JrState.MISSED;
            progress = 1;
            return;
        }
        // хвост окна: удар уже пришёл, а прыжка ещё не было — прыгать ещё не поздно
        if (lastHit != 0 && now - lastHit < 120 * MS && lastHitOnGround && !jumpedForLastHit()) {
            state = JrState.JUMP_NOW;
            progress = 1;
            zoneStart = 0.8f;
            return;
        }
        if (!hasPrediction) {
            state = JrState.WAIT;
            progress = 0;
            return;
        }
        dMs = (signalNs - now) / (double) MS;
        double total = BAR_HORIZON_MS + halfWindowMs;
        progress = (float) MathHelper.clamp((BAR_HORIZON_MS - dMs) / total, 0, 1);
        zoneStart = (float) ((BAR_HORIZON_MS - halfWindowMs) / total);

        boolean sure = confidence >= 0.2;
        if (sure && Math.abs(dMs) <= halfWindowMs) state = JrState.JUMP_NOW;
        else if (sure && dMs > halfWindowMs && dMs <= halfWindowMs + READY_LEAD_MS) state = JrState.READY;
        else {
            state = JrState.WAIT;
            if (dMs < -halfWindowMs) progress = 0;
        }
    }

    public static String[] debugLines() {
        return new String[]{
                String.format("hit  %dms ±%d (n=%d)", hitEma / MS, (long) (hitDev / MS), hitSamples),
                String.format("swing %dms ±%d (n=%d)", swingEma / MS, (long) (swingDev / MS), swingSamples),
                String.format("dist %.2f close %+.2f reach:%s face:%s", dist, closing, inReach ? "Y" : "N", facing ? "Y" : "N"),
                String.format("ping %dms lead %dms d=%+.0fms w=±%.0f", ping, leadNs / MS, hasPrediction ? dMs : 0.0, halfWindowMs),
                String.format("hits %d  ok %d  miss %d", hits, okCount, missCount)
        };
    }

    public static boolean hasTarget() {
        return targetId != null;
    }

    // ---------------------------------------------------------------- вспомогательное

    private static void updatePing(MinecraftClient mc, ClientPlayerEntity me) {
        try {
            if (mc.getNetworkHandler() != null) {
                PlayerListEntry e = mc.getNetworkHandler().getPlayerListEntry(me.getUuid());
                if (e != null) ping = e.getLatency();
            }
        } catch (Exception ignored) {}
    }

    private static void pollInput(MinecraftClient mc) {
        jumpDown = mc.options.jumpKey.isPressed();
        if (jumpDown && !prevJumpDown) lastJumpPress = System.nanoTime();
        prevJumpDown = jumpDown;
    }

    /** Те же проверки между тиками, чтобы нажатие пробела регистрировалось точнее, чем раз в 50 мс. */
    private static void pollInputFrame() {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.options == null) return;
        pollInput(mc);
    }

    private static AbstractClientPlayerEntity pickTarget(MinecraftClient mc, ClientPlayerEntity me, long now) {
        AbstractClientPlayerEntity best = null;
        double bestD = Double.MAX_VALUE;
        for (AbstractClientPlayerEntity p : mc.world.getPlayers()) {
            if (p == me || p.isSpectator()) continue;
            double d = me.distanceTo(p);
            if (targetId != null && p.getUuid().equals(targetId) && d <= MAX_RANGE + 2) return p; // держим текущего
            if (d <= MAX_RANGE && d < bestD) {
                bestD = d;
                best = p;
            }
        }
        if (best == null) {
            targetId = null;
            return null;
        }
        targetId = best.getUuid();
        if (!targetId.equals(historyOwner)) {
            resetHistory();
            historyOwner = targetId;
            prevDist = -1;
        }
        return best;
    }

    private static void resetHistory() {
        lastHit = 0; hitEma = 0; hitDev = 0; hitSamples = 0;
        lastSwing = 0; swingEma = 0; swingDev = 0; swingSamples = 0;
        hasPrediction = false;
        confidence = 0;
        evalPending = false;
        historyOwner = null;
        lastTargetSeen = 0;
    }

    private static void fullReset() {
        resetHistory();
        targetId = null;
        prevDist = -1;
        prevHurt = 0;
        missedUntil = 0;
        state = JrState.NO_TARGET;
        progress = 0;
    }
}
