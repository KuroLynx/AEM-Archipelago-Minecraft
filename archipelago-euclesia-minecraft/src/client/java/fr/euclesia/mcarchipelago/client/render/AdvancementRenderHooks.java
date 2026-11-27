package fr.euclesia.mcarchipelago.client.render;

//? if >=26.3 {
/*import com.mojang.renderpearl.api.pipeline.RenderPipeline;
*///?} else {
import com.mojang.blaze3d.pipeline.RenderPipeline;
//?}
import fr.euclesia.mcarchipelago.AEM;
import fr.euclesia.mcarchipelago.client.gui.AdvancementOpener;
import fr.euclesia.mcarchipelago.client.logic.LogicColors;
import fr.euclesia.mcarchipelago.client.logic.LogicProviders;
import fr.euclesia.mcarchipelago.client.logic.LogicState;
import fr.euclesia.mcarchipelago.registry.APLocationRegistry;
import fr.euclesia.mcarchipelago.registry.APTrackerRegistry;
import fr.euclesia.mcarchipelago.server.ap.HintLocationListener;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.resources.Identifier;

import java.util.Optional;

/**
 * Screen-agnostic tile-rendering logic for the Archipelago advancement tabs.
 *
 * <p>This is the single implementation both the vanilla advancement-screen mixins
 * ({@code AdvancementTabMixin}, {@code AdvancementTabTypeMixin}, {@code AdvancementWidgetMixin})
 * and any compat adapter for a screen-replacing mod (e.g.
 * {@code client.compat.advancementsreloaded}) call into — so adding support for another mod
 * that reimplements the advancement screen means writing thin mixins that call these methods at
 * that mod's own render call sites, never duplicating the logic itself.
 */
public final class AdvancementRenderHooks {
    private AdvancementRenderHooks() {}

    /** Whether {@code id} is the main Archipelago tab root (gets the logo instead of its item icon). */
    public static boolean isTabRoot(Identifier id) {
        return id != null && APTrackerRegistry.TAB_ROOT_ID.equals(id.toString());
    }

    public static void drawTabLogo(GuiGraphicsExtractor graphics, int x, int y) {
        ArchipelagoTabIcon.draw(graphics, x, y);
    }

    /** @return the 0xRRGGBB logic colour for {@code id}, or {@code null} to keep the frame as drawn. */
    public static Integer frameColor(Identifier id) {
        return id == null ? null : LogicColors.rgb(LogicProviders.stateFor(id));
    }

    /**
     * Draws tile {@code id}'s frame in its logic colour. A progressive tile part-way through its copies
     * fills gray (the received colour) from the right, one copy's width at a time: the red frame first,
     * then the same frame repainted gray and clipped to {@code received / count} of its width.
     */
    public static void drawFrame(GuiGraphicsExtractor graphics, RenderPipeline pipeline, Identifier sprite,
                                 int x, int y, int width, int height, Identifier id, int plainArgb) {
        Integer split = collectedSplitColor(id);
        if (split != null) {
            Optional<RecoloredSprites.Repaint> repaint =
                    RecoloredSprites.get(graphics, sprite, split, LogicColors.RGB_COLLECTED);
            if (repaint.isPresent()) {
                graphics.blit(pipeline, repaint.get().texture(), x, y, 0.0F, 0.0F, width, height,
                        repaint.get().width(), repaint.get().height());
                return;
            }
        }
        drawFrame(graphics, pipeline, sprite, x, y, width, height, id == null ? null : frameColor(id), plainArgb);
        int filled = Math.round(width * progress(id));
        if (filled <= 0 || filled >= width) {
            return;
        }
        graphics.enableScissor(x + width - filled, y, x + width, y + height);
        drawFrame(graphics, pipeline, sprite, x, y, width, height, LogicColors.RGB_CHECKED, plainArgb);
        graphics.disableScissor();
    }

    /**
     * A collected (blue) tile that is red or yellow in logic gets that colour in its frame's top-left
     * half, so a release or collect does not hide that the check was not reachable here. Null for
     * any other tile, including a collected one that is in logic (it stays plain blue).
     */
    private static Integer collectedSplitColor(Identifier id) {
        if (id == null || LogicProviders.stateFor(id) != LogicState.COLLECTED) {
            return null;
        }
        LogicState logic = LogicProviders.logicBehindCollected(id);
        return logic == LogicState.OUT_OF_LOGIC || logic == LogicState.GLITCHABLE ? LogicColors.rgb(logic) : null;
    }

    // Search: tiles that don't match are dimmed, frame and icon alike.
    private static final int SEARCH_DIM_ARGB = 0xB0000000;

    /** Dims a non-matching tile; call it after the tile (frame + icon) is drawn. */
    public static void drawSearchDim(GuiGraphicsExtractor graphics, int x, int y, int width, int height) {
        graphics.fill(x, y, x + width, y + height, SEARCH_DIM_ARGB);
    }

    /** Received share of a progressive unlock tile's copies, 0 for any other tile. */
    private static float progress(Identifier id) {
        if (id == null) {
            return 0;
        }
        APTrackerRegistry.Tracker tracker = AEM.ARCHIPELAGO.client().registries().apTrackers().get(id.toString());
        if (tracker == null || tracker.itemId() == null || tracker.count() <= 1
                || !APTrackerRegistry.KIND_UNLOCK.equals(tracker.kind())) {
            return 0;
        }
        int received = AEM.ARCHIPELAGO.client().registries().apItems().receivedCount(tracker.itemId());
        return Math.min(1.0F, received / (float) tracker.count());
    }

    /**
     * Draws an advancement tile's frame in its logic colour — the one call every screen's frame
     * redirect goes through, vanilla and compat adapters alike.
     *
     * <p>The frame is repainted rather than tinted ({@link RecoloredSprites}): the sprite's own
     * pixels are rewritten in the state's hue, keeping its shape, its bevels and its shading. A
     * tint could not do this job — it multiplies, so it can only darken, and it cannot put a colour
     * into artwork that has no such channel. Repainting also means the frame a tile normally has is
     * the frame it keeps: there is no need to swap a completed tile's gold frame for the plain one
     * first, the way tinting required.
     *
     * <p>{@code plainArgb} is what to draw with when the tile has no logic colour — pass
     * {@link #NO_TINT} for the sprite as-is, or a screen's own colour where it had one. It is also
     * what an unreadable sprite falls back to, rather than a tint.
     */
    public static void drawFrame(GuiGraphicsExtractor graphics, RenderPipeline pipeline, Identifier sprite,
                                 int x, int y, int width, int height, Integer rgb, int plainArgb) {
        if (rgb != null) {
            Optional<RecoloredSprites.Repaint> repaint = RecoloredSprites.get(graphics, sprite, rgb);
            if (repaint.isPresent()) {
                graphics.blit(pipeline, repaint.get().texture(), x, y, 0.0F, 0.0F, width, height,
                        repaint.get().width(), repaint.get().height());
                return;
            }
            // Nothing readable behind the sprite, which should not happen now that the pixels come
            // from the atlas. Draw it plainly rather than tinting: a frame in not-quite the state
            // colour reads as a state it is not, which is worse than a frame with no state on it.
        }
        if (plainArgb == NO_TINT) {
            graphics.blitSprite(pipeline, sprite, x, y, width, height);
        } else {
            graphics.blitSprite(pipeline, sprite, x, y, width, height, plainArgb);
        }
    }

    /** {@code plainArgb} for a screen that draws its uncoloured frames with no colour of its own. */
    public static final int NO_TINT = 0;

    /** Drops repainted frames after a resource reload — the artwork behind them may have changed. */
    public static void clearRepaints() {
        RecoloredSprites.clear();
    }

    /** @return {@code true} if a custom tile icon was drawn (caller should skip its own icon draw). */
    public static boolean tryDrawTileIcon(GuiGraphicsExtractor graphics, Identifier id, int x, int y) {
        return id != null && TrackerIconRenderer.tryRenderIcon(graphics, id, x, y);
    }

    /**
     * Draws the hint badge ({@link HintBadge}) on tile {@code id} if another slot's hinted item waits
     * behind it, given where the tile's icon was just drawn. Called straight after the icon, so the
     * badge sits over frame and icon. Nothing for a tile with no hint, or one already done. Also
     * draws the ring around a tile a hint alert's chat line just opened ({@link AdvancementOpener}).
     */
    public static void drawHintBadge(GuiGraphicsExtractor graphics, Identifier id, int iconX, int iconY) {
        if (id == null) {
            return;
        }
        AdvancementOpener.drawHighlight(graphics, id, iconX, iconY);
        APLocationRegistry locations = AEM.ARCHIPELAGO.client().registries().apLocations();
        Long locationId = locations.idForGameId(id.toString()).orElse(null);
        if (locationId == null) {
            APTrackerRegistry.Tracker tracker = AEM.ARCHIPELAGO.client().registries().apTrackers().get(id.toString());
            locationId = tracker == null ? null : tracker.locationId();
        }
        HintLocationListener.OwnHint hint = locationId == null ? null : HintLocationListener.ownHints().get(locationId);
        if (hint == null || locations.isChecked(locationId)) {
            return;
        }
        LogicState state = LogicProviders.stateFor(id);
        if (state == LogicState.CHECKED || state == LogicState.COLLECTED) {
            return;
        }
        HintBadge.draw(graphics, hint, state == LogicState.IN_LOGIC, iconX, iconY);
    }

    /** Hidden tracker tiles are sent by the server on purpose; always treat them as visible/hoverable. */
    public static boolean forceVisible() {
        return true;
    }
}
