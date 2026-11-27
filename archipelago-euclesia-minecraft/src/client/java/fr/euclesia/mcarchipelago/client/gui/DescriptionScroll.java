package fr.euclesia.mcarchipelago.client.gui;

import net.minecraft.client.gui.GuiGraphicsExtractor;

import java.util.List;

/**
 * Scrolls a long advancement description (the logic route lines can run long) inside the hover box
 * instead of letting the box grow off screen: the box shows {@link #VISIBLE_LINES} lines, the mouse
 * wheel over the hovered tile moves them, and a thin bar on the box's right edge shows where you are.
 *
 * <p>State is the one hovered widget: the scroll resets whenever the hover moves to another tile,
 * and a frame with no hover at all drops it, so the wheel goes back to scrolling the tab.
 */
public final class DescriptionScroll {
    public static final int VISIBLE_LINES = 10;
    private static final int LINE_HEIGHT = 9;
    private static final int TRACK_ARGB = 0x40FFFFFF;
    private static final int THUMB_ARGB = 0xFFA0A0A0;

    private static Object hovered;
    private static boolean seen;
    private static int offset;
    private static int max;
    private static int visible = VISIBLE_LINES;

    private DescriptionScroll() {}

    /** Start of an advancement-screen frame: a widget not hovered during the last one is let go. */
    public static void frameStart() {
        if (!seen) {
            hovered = null;
        }
        seen = false;
    }

    /**
     * The lines of {@code widget}'s description to show this frame; call from its hover drawing.
     * {@code fit} is how many lines fit on screen: the window shrinks to it, at least one line.
     */
    public static <T> List<T> window(Object widget, List<T> lines, int fit) {
        if (widget != hovered) {
            hovered = widget;
            offset = 0;
        }
        seen = true;
        visible = Math.clamp(fit, 1, VISIBLE_LINES);
        max = Math.max(0, lines.size() - visible);
        offset = Math.min(offset, max);
        return max == 0 ? lines : lines.subList(offset, offset + visible);
    }

    /** Mouse wheel: scrolls the hovered description if it overflows. {@code true} when it took the event. */
    public static boolean scroll(double amount) {
        if (hovered == null || max == 0 || amount == 0) {
            return false;
        }
        offset = Math.clamp(offset - (long) Math.signum(amount), 0, max);
        return true;
    }

    /** The bar, against the right border of a box whose description lines start at {@code top}. */
    public static void drawBar(GuiGraphicsExtractor graphics, int boxRight, int top) {
        if (max == 0) {
            return;
        }
        int height = visible * LINE_HEIGHT;
        int left = boxRight - 4;
        int thumb = Math.max(6, height * visible / (visible + max));
        int thumbTop = top + (height - thumb) * offset / max;
        graphics.fill(left, top, left + 2, top + height, TRACK_ARGB);
        graphics.fill(left, thumbTop, left + 2, thumbTop + thumb, THUMB_ARGB);
    }
}
