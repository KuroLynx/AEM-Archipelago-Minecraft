package fr.euclesia.mcarchipelago.client.toast;

import fr.euclesia.mcarchipelago.client.render.TrackerIconRenderer;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;

/**
 * One "hinted location available" toast, laid out like vanilla's advancement toast: its background
 * sprite, the advancement's icon on the left, the heading in the hinted item's classification colour
 * and the detail line under it. A line too wide for the toast slides back and forth inside it,
 * pausing at each end.
 *
 * @param advancement the tile, for a tracker tile's own head icon
 * @param rgb  the classification colour, 0xRRGGBB
 * @param line the advancement's title
 */
public record HintToast(Identifier advancement, ItemStack icon, int rgb, Component line) {
    public static final int WIDTH = 160;
    public static final int HEIGHT = 32;
    private static final Identifier BACKGROUND = Identifier.withDefaultNamespace("toast/advancement");
    private static final Component HEADING = Component.translatable("toast.aem.hint.title");
    private static final int TEXT_X = 30;
    private static final int TEXT_WIDTH = WIDTH - TEXT_X - 6;
    private static final long PAUSE_MS = 1000;
    private static final int SCROLL_PX_PER_S = 25;

    /** Draws the toast with its top-left corner at the current pose origin. */
    public void draw(GuiGraphicsExtractor graphics, Font font) {
        graphics.blitSprite(RenderPipelines.GUI_TEXTURED, BACKGROUND, 0, 0, WIDTH, HEIGHT);
        drawLine(graphics, font, HEADING.getString(), 7, 0xFF000000 | rgb);
        drawLine(graphics, font, line.getString(), 18, 0xFFFFFFFF);
        if (!TrackerIconRenderer.tryRenderIcon(graphics, advancement, 8, 8)) {
            graphics.fakeItem(icon, 8, 8);
        }
    }

    /** One line of text at {@code y}; wider than the text area, it slides back and forth, clipped to it. */
    private static void drawLine(GuiGraphicsExtractor graphics, Font font, String text, int y, int argb) {
        int overflow = font.width(text) - TEXT_WIDTH;
        if (overflow <= 0) {
            graphics.text(font, text, TEXT_X, y, argb, false);
            return;
        }
        // Pause, slide left, pause, slide back: all toasts share the one clock.
        long slide = overflow * 1000L / SCROLL_PX_PER_S;
        long cycle = 2 * (PAUSE_MS + slide);
        long t = System.currentTimeMillis() % cycle;
        long along = t < PAUSE_MS ? 0
                : t < PAUSE_MS + slide ? t - PAUSE_MS
                : t < 2 * PAUSE_MS + slide ? slide
                : cycle - t;
        graphics.enableScissor(TEXT_X, 0, TEXT_X + TEXT_WIDTH, HEIGHT);
        graphics.text(font, text, TEXT_X - (int) (along * overflow / slide), y, argb, false);
        graphics.disableScissor();
    }
}
