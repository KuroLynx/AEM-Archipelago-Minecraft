package fr.euclesia.mcarchipelago.client.toast;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;

/**
 * One "hinted location available" toast, laid out like vanilla's advancement toast: its background
 * sprite, the advancement's icon on the left, the heading in the hinted item's classification colour
 * and the detail line under it, trimmed to fit.
 *
 * @param rgb  the classification colour, 0xRRGGBB
 * @param line "&lt;advancement&gt;: &lt;item&gt; for &lt;receiver&gt;"
 */
public record HintToast(ItemStack icon, int rgb, Component line) {
    public static final int WIDTH = 160;
    public static final int HEIGHT = 32;
    private static final Identifier BACKGROUND = Identifier.withDefaultNamespace("toast/advancement");
    private static final Component HEADING = Component.translatable("toast.aem.hint.title");
    private static final int TEXT_X = 30;
    private static final int TEXT_RIGHT_MARGIN = 6;

    /** Draws the toast with its top-left corner at the current pose origin. */
    public void draw(GuiGraphicsExtractor graphics, Font font) {
        graphics.blitSprite(RenderPipelines.GUI_TEXTURED, BACKGROUND, 0, 0, WIDTH, HEIGHT);
        int textWidth = WIDTH - TEXT_X - TEXT_RIGHT_MARGIN;
        graphics.text(font, font.plainSubstrByWidth(HEADING.getString(), textWidth), TEXT_X, 7, 0xFF000000 | rgb, false);
        graphics.text(font, font.plainSubstrByWidth(line.getString(), textWidth), TEXT_X, 18, 0xFFFFFFFF, false);
        graphics.fakeItem(icon, 8, 8);
    }
}
