package com.jumpresetpredict;

import net.minecraft.client.gui.Click;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.SliderWidget;
import net.minecraft.text.Text;

import java.util.function.BooleanSupplier;
import java.util.function.DoubleConsumer;

/** Настройки: слева ползунки, справа переключатели. HUD перетаскивается мышью. */
public class JrConfigScreen extends Screen {
    private boolean dragging;
    private double grabX, grabY;
    private int previewIdx = 0;
    private long lastSwitch = System.currentTimeMillis();

    private static final JrHud.Preview[] PREVIEWS = {
            new JrHud.Preview(JrState.WAIT, 0.2f, 0.62),
            new JrHud.Preview(JrState.READY, 0.65f, 0.78),
            new JrHud.Preview(JrState.JUMP_NOW, 1.0f, 0.86),
            new JrHud.Preview(JrState.MISSED, 1.0f, 0.55),
            new JrHud.Preview(JrState.NO_TARGET, 0f, 0.0)
    };

    public JrConfigScreen() {
        super(Text.literal("JumpReset Predict"));
    }

    @Override
    protected void init() {
        JrConfig c = JrConfig.INSTANCE;
        int cx = width / 2;
        int w = 150;
        int lx = cx - w - 5;
        int rx = cx + 5;
        int y = 28;
        int step = 22;

        // левая колонка — ползунки
        addDrawableChild(new ValueSlider(lx, y, w, 20, "Размер", c.scale, 0.5, 3.0, v -> Math.round(v * 100) + "%",
                v -> JrConfig.INSTANCE.scale = (float) v));
        addDrawableChild(new ValueSlider(lx, y + step, w, 20, "Чувствительность", c.sensitivity, 0.5, 2.0,
                v -> String.format("%.2f", v), v -> JrConfig.INSTANCE.sensitivity = (float) v));
        addDrawableChild(new ValueSlider(lx, y + step * 2, w, 20, "Окно", c.windowMs, 60, 400,
                v -> Math.round(v) + " мс", v -> JrConfig.INSTANCE.windowMs = (int) Math.round(v)));
        addDrawableChild(new ValueSlider(lx, y + step * 3, w, 20, "Компенс. пинга", c.pingCompensation, 0, 150,
                v -> Math.round(v) + "%", v -> JrConfig.INSTANCE.pingCompensation = (int) Math.round(v)));

        // правая колонка — переключатели
        addToggle(rx, y, w, "Мод", () -> JrConfig.INSTANCE.enabled, () -> JrConfig.INSTANCE.enabled = !JrConfig.INSTANCE.enabled);
        addToggle(rx, y + step, w, "Тайминг-бар", () -> JrConfig.INSTANCE.showTimingBar, () -> JrConfig.INSTANCE.showTimingBar = !JrConfig.INSTANCE.showTimingBar);
        addToggle(rx, y + step * 2, w, "Уверенность", () -> JrConfig.INSTANCE.showConfidence, () -> JrConfig.INSTANCE.showConfidence = !JrConfig.INSTANCE.showConfidence);
        addToggle(rx, y + step * 3, w, "Звук", () -> JrConfig.INSTANCE.sound, () -> JrConfig.INSTANCE.sound = !JrConfig.INSTANCE.sound);
        addToggle(rx, y + step * 4, w, "Debug", () -> JrConfig.INSTANCE.debug, () -> JrConfig.INSTANCE.debug = !JrConfig.INSTANCE.debug);

        int by = y + step * 5 + 4;
        addDrawableChild(ButtonWidget.builder(Text.literal("Сбросить всё"), b -> {
            JrConfig.INSTANCE.reset();
            clearAndInit();
        }).dimensions(lx, by, w, 20).build());
        addDrawableChild(ButtonWidget.builder(Text.literal("Готово"), b -> close())
                .dimensions(rx, by, w, 20).build());
    }

    private void addToggle(int x, int y, int w, String name, BooleanSupplier get, Runnable flip) {
        ButtonWidget btn = ButtonWidget.builder(Text.literal(name + ": " + (get.getAsBoolean() ? "ВКЛ" : "ВЫКЛ")), b -> {
            flip.run();
            b.setMessage(Text.literal(name + ": " + (get.getAsBoolean() ? "ВКЛ" : "ВЫКЛ")));
        }).dimensions(x, y, w, 20).build();
        addDrawableChild(btn);
    }

    @Override
    public void renderBackground(DrawContext ctx, int mouseX, int mouseY, float delta) {
        ctx.fill(0, 0, width, height, 0x88000000);
    }

    @Override
    public void render(DrawContext ctx, int mouseX, int mouseY, float delta) {
        super.render(ctx, mouseX, mouseY, delta);
        long now = System.currentTimeMillis();
        if (now - lastSwitch > 1400) {
            previewIdx = (previewIdx + 1) % PREVIEWS.length;
            lastSwitch = now;
        }
        JrHud.render(ctx, delta, PREVIEWS[previewIdx]);
        ctx.drawCenteredTextWithShadow(textRenderer, "Перетащи индикатор мышью (рядом с прицелом)", width / 2, 10, 0xFFFFFFFF);
    }

    private boolean overHud(double mx, double my) {
        int x = JrHud.originX(width), y = JrHud.originY(height);
        return mx >= x - 3 && mx <= x + JrHud.pixelW() + 3 && my >= y - 3 && my <= y + JrHud.pixelH() + 3;
    }

    @Override
    public boolean mouseClicked(Click click, boolean doubled) {
        if (super.mouseClicked(click, doubled)) return true;
        if (click.button() == 0 && overHud(click.x(), click.y())) {
            dragging = true;
            grabX = click.x() - JrHud.originX(width);
            grabY = click.y() - JrHud.originY(height);
            return true;
        }
        return false;
    }

    @Override
    public boolean mouseDragged(Click click, double dx, double dy) {
        if (dragging) {
            double left = click.x() - grabX;
            double top = click.y() - grabY;
            left = Math.max(0, Math.min(width - JrHud.pixelW(), left));
            top = Math.max(0, Math.min(height - JrHud.pixelH(), top));
            JrConfig.INSTANCE.offsetX = (float) (left + JrHud.pixelW() / 2.0 - width / 2.0);
            JrConfig.INSTANCE.offsetY = (float) (top - height / 2.0);
            return true;
        }
        return super.mouseDragged(click, dx, dy);
    }

    @Override
    public boolean mouseReleased(Click click) {
        dragging = false;
        return super.mouseReleased(click);
    }

    @Override
    public void removed() {
        JrConfig.save();
    }

    private static class ValueSlider extends SliderWidget {
        private final String name;
        private final double min, max;
        private final java.util.function.DoubleFunction<String> fmt;
        private final DoubleConsumer setter;

        ValueSlider(int x, int y, int w, int h, String name, double current, double min, double max,
                    java.util.function.DoubleFunction<String> fmt, DoubleConsumer setter) {
            super(x, y, w, h, Text.empty(), (current - min) / (max - min));
            this.name = name;
            this.min = min;
            this.max = max;
            this.fmt = fmt;
            this.setter = setter;
            updateMessage();
        }

        private double real() {
            return min + value * (max - min);
        }

        @Override
        protected void updateMessage() {
            setMessage(Text.literal(name + ": " + fmt.apply(real())));
        }

        @Override
        protected void applyValue() {
            setter.accept(real());
        }
    }
}
