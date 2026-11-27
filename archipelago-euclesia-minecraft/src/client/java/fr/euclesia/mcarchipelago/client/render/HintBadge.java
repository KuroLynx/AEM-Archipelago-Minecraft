package fr.euclesia.mcarchipelago.client.render;

import fr.euclesia.mcarchipelago.client.logic.LogicColors;
import fr.euclesia.mcarchipelago.server.ap.ArchipelagoChatListener;
import fr.euclesia.mcarchipelago.server.ap.HintLocationListener.OwnHint;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.advancements.AdvancementWidgetType;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import org.joml.Vector2f;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * The hint badge on an advancement tile: a small diamond in the tile's top-left corner, filled with
 * the hinted item's classification colour, carrying "!" when the location is in logic and "?" when
 * it is not yet. A hint the receiver marked priority gets a gold outline instead of the dark one; one
 * they marked avoid is drawn at half alpha. Drawn pixel by pixel with {@code fill}, like
 * {@code HintHoldTracker}'s box, in the badge's own palette rather than as a tint over anything.
 *
 * <p>Hovering the diamond shows the hint in a box of its own, in the advancement tooltip's style.
 * The tiles are drawn inside whatever pose the screen set up (Advancements Reloaded translates its
 * tree), so the hit-test maps the badge's corners through that pose into screen space and compares
 * them with the mouse there, and the box itself is drawn after the whole screen, in screen space, by
 * {@link #drawTooltip}. While a badge is hovered the tile's own tooltip is held back
 * ({@link #hovered}), as the two would sit on top of each other.
 *
 * <p>Per frame: {@link #beginFrame} with the mouse, the tiles draw their badges, then
 * {@link #drawTooltip}. Render thread only.
 */
public final class HintBadge {
    /** The diamond's width and height; odd, so it has a centre pixel for the glyph's stem. */
    private static final int SIZE = 11;
    private static final int HALF = SIZE / 2;
    // From the icon's top-left: the diamond centres on the frame's corner area, overlapping the
    // icon slightly, like a notification badge.
    private static final int OFFSET = -2;
    private static final int OUTLINE_RGB = 0x1A1A1A;
    private static final int PRIORITY_RGB = LogicColors.rgb(ChatFormatting.GOLD);
    private static final int GLYPH_RGB = 0x000000;
    private static final int OPAQUE = 0xFF000000;
    private static final int HALF_ALPHA = 0x80000000;

    // The glyphs, one string per row from the diamond's third row, '#' for a pixel; three columns
    // centred on the stem.
    private static final String[] IN_LOGIC_GLYPH = {".#.", ".#.", ".#.", ".#.", "...", ".#."};
    private static final String[] OUT_OF_LOGIC_GLYPH = {".#.", "#.#", "..#", ".#.", "...", ".#."};
    private static final int GLYPH_TOP = 2;

    private static final Identifier BAR_SPRITE = AdvancementWidgetType.UNOBTAINED.boxSprite();
    private static final Identifier BODY_SPRITE = Identifier.withDefaultNamespace("advancements/title_box");
    private static final int BAR_HEIGHT = 26;
    private static final int LINE_HEIGHT = 9;
    private static final int PADDING = 5;
    private static final int MAX_WIDTH = 300;

    /** Vanilla's advancement-description grey. */
    private static final int DESCRIPTION_RGB = 0xAAAAAA;

    private record Hovered(OwnHint hint, boolean inLogic) {}

    private record Line(String text, int rgb) {}

    private static int mouseX;
    private static int mouseY;
    private static Hovered hovered;

    private HintBadge() {}

    /** Called before the screen draws, with its mouse position; forgets last frame's hover. */
    public static void beginFrame(int x, int y) {
        mouseX = x;
        mouseY = y;
        hovered = null;
    }

    /** Whether a badge is under the mouse this frame, so the tile's own tooltip should stay hidden. */
    public static boolean hovered() {
        return hovered != null;
    }

    /** Draws a badge for {@code hint} on the tile whose icon is at ({@code iconX}, {@code iconY}). */
    static void draw(GuiGraphicsExtractor graphics, OwnHint hint, boolean inLogic, int iconX, int iconY) {
        int left = iconX + OFFSET - HALF;
        int top = iconY + OFFSET - HALF;
        int alpha = hint.status() == OwnHint.STATUS_AVOID ? HALF_ALPHA : OPAQUE;
        int outline = alpha | (hint.status() == OwnHint.STATUS_PRIORITY ? PRIORITY_RGB : OUTLINE_RGB);
        int fill = alpha | LogicColors.rgb(ArchipelagoChatListener.itemColor(hint.flags()));
        // Row by row: an outline pixel at each end, the fill between. Nothing is drawn twice, so a
        // half-alpha badge fades evenly.
        for (int row = 0; row < SIZE; row++) {
            int half = HALF - Math.abs(row - HALF);
            int start = left + HALF - half;
            int end = left + HALF + half;
            int py = top + row;
            graphics.fill(start, py, start + 1, py + 1, outline);
            if (half > 0) {
                graphics.fill(end, py, end + 1, py + 1, outline);
                graphics.fill(start + 1, py, end, py + 1, fill);
            }
        }
        String[] glyph = inLogic ? IN_LOGIC_GLYPH : OUT_OF_LOGIC_GLYPH;
        for (int row = 0; row < glyph.length; row++) {
            for (int col = 0; col < 3; col++) {
                if (glyph[row].charAt(col) == '#') {
                    int px = left + HALF - 1 + col;
                    int py = top + GLYPH_TOP + row;
                    graphics.fill(px, py, px + 1, py + 1, alpha | GLYPH_RGB);
                }
            }
        }

        // The badge's box in screen space, through whatever pose the screen draws its tiles in.
        Vector2f from = graphics.pose().transformPosition(left, top, new Vector2f());
        Vector2f to = graphics.pose().transformPosition(left + SIZE, top + SIZE, new Vector2f());
        if (mouseX >= Math.min(from.x, to.x) && mouseX < Math.max(from.x, to.x)
                && mouseY >= Math.min(from.y, to.y) && mouseY < Math.max(from.y, to.y)
                && graphics.containsPointInScissor(mouseX, mouseY)) { // not a badge scrolled out of view
            hovered = new Hovered(hint, inLogic);
        }
    }

    /**
     * Draws the hovered badge's box, if any, above everything the screen drew: a title bar in the
     * classification colour reading "Hinted" (vanilla's tile bar, repainted, not tinted), then the
     * item, who it is for, whether it is in logic and the receiver's mark, if any.
     */
    public static void drawTooltip(GuiGraphicsExtractor graphics) {
        Hovered shown = hovered;
        if (shown == null) {
            return;
        }
        OwnHint hint = shown.hint();
        int rgb = LogicColors.rgb(ArchipelagoChatListener.itemColor(hint.flags()));
        Font font = Minecraft.getInstance().font;
        String title = Component.translatable("gui.aem.hint.badge.title").getString();
        List<Line> lines = new ArrayList<>();
        lines.add(new Line(hint.item(), rgb));
        lines.add(new Line(Component.translatable("gui.aem.hint.badge.for", hint.receiver()).getString(),
                DESCRIPTION_RGB));
        lines.add(shown.inLogic()
                ? new Line(Component.translatable("gui.aem.hint.badge.in_logic").getString(), LogicColors.RGB_IN_LOGIC)
                : new Line(Component.translatable("gui.aem.hint.badge.not_in_logic").getString(),
                        LogicColors.RGB_OUT_OF_LOGIC));
        switch (hint.status()) {
            case OwnHint.STATUS_PRIORITY -> lines.add(
                    new Line(Component.translatable("gui.aem.hint.badge.priority").getString(), PRIORITY_RGB));
            case OwnHint.STATUS_NO_PRIORITY -> lines.add(
                    new Line(Component.translatable("gui.aem.hint.badge.no_priority").getString(), DESCRIPTION_RGB));
            case OwnHint.STATUS_AVOID -> lines.add(
                    new Line(Component.translatable("gui.aem.hint.badge.avoid").getString(), DESCRIPTION_RGB));
            default -> { }
        }

        int width = font.width(title);
        for (Line line : lines) {
            width = Math.max(width, font.width(line.text()));
        }
        width = Math.min(width + PADDING * 2, MAX_WIDTH);
        int height = BAR_HEIGHT + lines.size() * LINE_HEIGHT + 6; // vanilla's description box: 6 below the text

        // Beside the cursor, kept on screen.
        int x = Math.min(mouseX + 12, graphics.guiWidth() - width);
        int y = Math.clamp(mouseY - 12, 0, Math.max(0, graphics.guiHeight() - height));

        graphics.nextStratum();
        graphics.blitSprite(RenderPipelines.GUI_TEXTURED, BODY_SPRITE, x, y, width, height);
        drawBar(graphics, x, y, width, rgb);
        graphics.text(font, font.plainSubstrByWidth(title, width - PADDING * 2), x + PADDING, y + 9, 0xFFFFFFFF);
        for (int i = 0; i < lines.size(); i++) {
            graphics.text(font, font.plainSubstrByWidth(lines.get(i).text(), width - PADDING * 2),
                    x + PADDING, y + BAR_HEIGHT + i * LINE_HEIGHT, OPAQUE | lines.get(i).rgb(), false);
        }
    }

    /**
     * Vanilla's tile bar redrawn in {@code rgb}: the repainted sprite drawn the way vanilla draws a
     * bar of any width, its left part from the sprite's left edge and its right part from the
     * sprite's right edge, so both rounded ends survive. The plain bar if the sprite cannot be read.
     */
    private static void drawBar(GuiGraphicsExtractor graphics, int x, int y, int width, int rgb) {
        Optional<RecoloredSprites.Repaint> repaint = RecoloredSprites.get(graphics, BAR_SPRITE, rgb);
        if (repaint.isEmpty()) {
            graphics.blitSprite(RenderPipelines.GUI_TEXTURED, BAR_SPRITE, x, y, width, BAR_HEIGHT);
            return;
        }
        RecoloredSprites.Repaint bar = repaint.get();
        int leftPart = Math.min(width / 2, bar.width());
        int rightPart = Math.min(width - leftPart, bar.width());
        graphics.blit(RenderPipelines.GUI_TEXTURED, bar.texture(), x, y, 0.0F, 0.0F, leftPart, BAR_HEIGHT,
                bar.width(), bar.height());
        graphics.blit(RenderPipelines.GUI_TEXTURED, bar.texture(), x + width - rightPart, y,
                bar.width() - rightPart, 0.0F, rightPart, BAR_HEIGHT, bar.width(), bar.height());
    }
}
