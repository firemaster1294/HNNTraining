package com.icemaster1294.hnntraining.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.network.chat.Component;

/** Flat dark button with an HNN-green outline, matching the Simulation Chamber. */
final class TerminalButton extends AbstractWidget {
    private static final int LIME = 0xFF00FFC0;
    private static final int DIM_LIME = 0xFF198C78;
    private static final int DISABLED_BORDER = 0xFF2A3836;

    private static final double SCROLL_SPEED = 22.0; // pixels per second
    private static final double SCROLL_PAUSE = 1.2;  // seconds at each end

    private final Runnable action;
    private String scrolled = "";
    private long scrollStart;
    private int textColor = 0xFFFFFF;
    private boolean highlighted;
    private Component tooltip;

    TerminalButton(int x, int y, int w, int h, Runnable action) {
        super(x, y, w, h, Component.empty());
        this.action = action;
    }

    void set(Component label, int color, boolean highlighted) {
        setMessage(label);
        this.textColor = color;
        this.highlighted = highlighted;
    }

    /** Tooltip shown when hovering */
    void setHint(Component tooltip) {
        this.tooltip = tooltip;
    }

    Component hint() {
        return tooltip;
    }

    @Override
    public void onClick(double mouseX, double mouseY) {
        action.run();
    }

    @Override
    protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        boolean hot = active && isHoveredOrFocused();
        int border = !active ? DISABLED_BORDER : (highlighted && hot ? 0xFFB8FFEE : highlighted || hot ? LIME : DIM_LIME);
        int bg = highlighted ? (hot ? 0xFF1D5A4E : 0xFF10332D) : (hot ? 0xFF16221F : 0xFF0A1211);
        g.fill(getX(), getY(), getX() + width, getY() + height, border);
        g.fill(getX() + 1, getY() + 1, getX() + width - 1, getY() + height - 1, bg);
        Font font = Minecraft.getInstance().font;
        int color = hot ? brighten(textColor) : textColor;
        String text = getMessage().getString();
        int avail = width - 6;
        int fullWidth = font.width(text);
        int textY = getY() + (height - 8) / 2;
        if (fullWidth <= avail) {
            g.drawString(font, text, getX() + (width - fullWidth) / 2, textY, color, false);
        } else { // too long: scroll it back and forth inside the button
            if (!text.equals(scrolled)) {
                scrolled = text;
                scrollStart = System.currentTimeMillis();
            }
            int shift = Math.round(scrollOffset(fullWidth - avail, (System.currentTimeMillis() - scrollStart) / 1000.0));
            g.enableScissor(getX() + 3, getY() + 1, getX() + width - 3, getY() + height - 1);
            g.drawString(font, text, getX() + 3 - shift, textY, color, false);
            g.disableScissor();
        }
    }

    /** Pause, scroll to the end, pause, scroll back; repeats. */
    private static float scrollOffset(int overflow, double seconds) {
        double travel = overflow / SCROLL_SPEED;
        double t = seconds % (2 * (SCROLL_PAUSE + travel));
        if (t < SCROLL_PAUSE) return 0f;
        t -= SCROLL_PAUSE;
        if (t < travel) return (float) (t * SCROLL_SPEED);
        t -= travel;
        if (t < SCROLL_PAUSE) return overflow;
        t -= SCROLL_PAUSE;
        return (float) (overflow - t * SCROLL_SPEED);
    }

    private static int brighten(int rgb) {
        int r = (rgb >> 16) & 0xFF, gr = (rgb >> 8) & 0xFF, b = rgb & 0xFF;
        r += (int) ((255 - r) * 0.45); gr += (int) ((255 - gr) * 0.45); b += (int) ((255 - b) * 0.45);
        return (rgb & 0xFF000000) | (r << 16) | (gr << 8) | b;
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput output) {
        defaultButtonNarrationText(output);
    }
}
