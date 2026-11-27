package fr.euclesia.mcarchipelago.client.mixin;

import fr.euclesia.mcarchipelago.client.gui.AdvancementOpener;
import fr.euclesia.mcarchipelago.client.render.AdvancementRenderHooks;
import fr.euclesia.mcarchipelago.client.render.ArchipelagoTabIcon;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.advancements.AdvancementNode;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.advancements.AdvancementTab;
import net.minecraft.client.gui.screens.advancements.AdvancementWidget;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Map;

/**
 * Flags when the Archipelago tracker tab's button icon is being extracted, so
 * {@code AdvancementTabTypeMixin} can swap in the logo at the vanilla-computed icon position.
 */
@Mixin(AdvancementTab.class)
public abstract class AdvancementTabMixin {
    // 26.3 hands the root out as its holder rather than its node.
    //? if >=26.3 {
    /*@Shadow
    public abstract net.minecraft.advancements.AdvancementHolder getRootAdvancement();
    *///?} else {
    @Shadow
    public abstract AdvancementNode getRootNode();
    //?}

    // From 26.2 the tab works out the hovered tile once per game tick (tick() -> isMouseOver), not per frame, so
    // the widget's isMouseOver hook only sees a hover on one frame in several: tile picks for the
    // logic report landed on the third click and hint holds kept resetting. Report the tab's stored
    // hover every frame instead.
    //? if >=26.2 {
    /*@Shadow
    private net.minecraft.client.gui.screens.advancements.AdvancementWidget hovered;

    @Inject(method = "extractContents(Lnet/minecraft/client/gui/GuiGraphicsExtractor;II)V", at = @At("HEAD"))
    private void archipelago_euclesia$reportHovered(GuiGraphicsExtractor graphics, int x, int y, CallbackInfo ci) {
        if (hovered != null) {
            fr.euclesia.mcarchipelago.client.hint.HintHoldTracker.reportHover(
                    ((AdvancementWidgetAccessor) hovered).archipelago_euclesia$getAdvancementNode().holder().id());
        }
    }
    *///?}

    // Vanilla's view onto the tree is 234x113, and a tile's frame is 26x26 drawn 3 right of its x.
    @Unique
    private static final int ARCHIPELAGO_EUCLESIA$VIEW_WIDTH = 234;
    @Unique
    private static final int ARCHIPELAGO_EUCLESIA$VIEW_HEIGHT = 113;
    @Unique
    private static final int ARCHIPELAGO_EUCLESIA$TILE_CENTRE_X = 16;
    @Unique
    private static final int ARCHIPELAGO_EUCLESIA$TILE_CENTRE_Y = 13;

    @Shadow
    @Final
    private Map<AdvancementHolder, AdvancementWidget> widgets;
    @Shadow
    private double scrollX;
    @Shadow
    private double scrollY;
    @Shadow
    private boolean centered;
    @Shadow
    private int minX;
    @Shadow
    private int minY;
    @Shadow
    private int maxX;
    @Shadow
    private int maxY;

    @Shadow
    public abstract void scroll(double x, double y);

    @Shadow
    public abstract boolean canScrollHorizontally();

    @Shadow
    public abstract boolean canScrollVertically();

    /**
     * Centres the view on the tile {@link AdvancementOpener} was asked to show, the first time this
     * tab draws it. Runs before vanilla's own first-draw centring (on the whole tree) and does that
     * first itself, then moves each axis the tree is too big for onto the tile; {@code scroll} clamps
     * the result to the tree's edges the way dragging does.
     */
    @Inject(method = "extractContents(Lnet/minecraft/client/gui/GuiGraphicsExtractor;II)V", at = @At("HEAD"))
    private void archipelago_euclesia$focus(GuiGraphicsExtractor graphics, int x, int y, CallbackInfo ci) {
        Identifier target = AdvancementOpener.focus();
        if (target == null) {
            return;
        }
        for (Map.Entry<AdvancementHolder, AdvancementWidget> entry : widgets.entrySet()) {
            if (!entry.getKey().id().equals(target)) {
                continue;
            }
            if (!centered) {
                scrollX = ARCHIPELAGO_EUCLESIA$VIEW_WIDTH / 2 - (maxX + minX) / 2;
                scrollY = ARCHIPELAGO_EUCLESIA$VIEW_HEIGHT / 2 - (maxY + minY) / 2;
                centered = true;
            }
            AdvancementWidget widget = entry.getValue();
            if (canScrollHorizontally()) {
                scrollX = ARCHIPELAGO_EUCLESIA$VIEW_WIDTH / 2 - widget.getX() - ARCHIPELAGO_EUCLESIA$TILE_CENTRE_X;
            }
            if (canScrollVertically()) {
                scrollY = ARCHIPELAGO_EUCLESIA$VIEW_HEIGHT / 2 - widget.getY() - ARCHIPELAGO_EUCLESIA$TILE_CENTRE_Y;
            }
            scroll(0, 0);
            AdvancementOpener.focused();
            return;
        }
    }

    @Inject(method = "extractIcon(Lnet/minecraft/client/gui/GuiGraphicsExtractor;II)V", at = @At("HEAD"))
    private void archipelago_euclesia$markIconStart(GuiGraphicsExtractor graphics, int x, int y, CallbackInfo ci) {
        //? if >=26.3 {
        /*net.minecraft.advancements.AdvancementHolder root = getRootAdvancement();
        ArchipelagoTabIcon.rendering = AdvancementRenderHooks.isTabRoot(root == null ? null : root.id());
        *///?} else {
        AdvancementNode root = getRootNode();
        ArchipelagoTabIcon.rendering =
                AdvancementRenderHooks.isTabRoot(root == null ? null : root.holder().id());
        //?}
    }

    @Inject(method = "extractIcon(Lnet/minecraft/client/gui/GuiGraphicsExtractor;II)V", at = @At("RETURN"))
    private void archipelago_euclesia$markIconEnd(GuiGraphicsExtractor graphics, int x, int y, CallbackInfo ci) {
        ArchipelagoTabIcon.rendering = false;
    }
}
