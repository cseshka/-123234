package com.jumpresetpredict;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;

import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;

public class JrConfig {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("jumpresetpredict.json");
    public static JrConfig INSTANCE = new JrConfig();

    public boolean enabled = true;
    /** Позиция HUD: смещение центра от центра экрана (X) и верха от центра экрана (Y), в GUI-пикселях. */
    public float offsetX = 0f;
    public float offsetY = 24f;
    public float scale = 1.0f;
    /** Скорость адаптации к ритму противника (0.5..2.0). */
    public float sensitivity = 1.0f;
    /** Ширина окна JUMP NOW, мс (60..400). */
    public int windowMs = 140;
    /** Какая доля одностороннего пинга (ping/2) вычитается из момента сигнала, % (0..150). */
    public int pingCompensation = 100;
    public boolean showTimingBar = true;
    public boolean showConfidence = true;
    public boolean sound = false;
    public boolean debug = false;

    public static void load() {
        try (Reader r = Files.newBufferedReader(FILE)) {
            JrConfig c = GSON.fromJson(r, JrConfig.class);
            if (c != null) INSTANCE = c;
        } catch (Exception ignored) {
            INSTANCE = new JrConfig();
        }
        INSTANCE.clamp();
    }

    public static void save() {
        INSTANCE.clamp();
        try (Writer w = Files.newBufferedWriter(FILE)) {
            GSON.toJson(INSTANCE, w);
        } catch (Exception ignored) {}
    }

    public void clamp() {
        scale = Math.max(0.5f, Math.min(3f, scale));
        sensitivity = Math.max(0.5f, Math.min(2f, sensitivity));
        windowMs = Math.max(60, Math.min(400, windowMs));
        pingCompensation = Math.max(0, Math.min(150, pingCompensation));
        offsetX = Math.max(-2000f, Math.min(2000f, offsetX));
        offsetY = Math.max(-2000f, Math.min(2000f, offsetY));
    }

    public void reset() {
        JrConfig d = new JrConfig();
        enabled = d.enabled; offsetX = d.offsetX; offsetY = d.offsetY; scale = d.scale;
        sensitivity = d.sensitivity; windowMs = d.windowMs; pingCompensation = d.pingCompensation;
        showTimingBar = d.showTimingBar; showConfidence = d.showConfidence; sound = d.sound; debug = d.debug;
    }
}
