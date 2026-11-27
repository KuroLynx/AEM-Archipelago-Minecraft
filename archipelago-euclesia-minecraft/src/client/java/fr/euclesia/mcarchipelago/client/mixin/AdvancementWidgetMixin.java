package fr.euclesia.mcarchipelago.client.mixin;

//? if >=26.3 {
/*import com.mojang.renderpearl.api.pipeline.RenderPipeline;
*///?} else {
import com.mojang.blaze3d.pipeline.RenderPipeline;
//?}
import fr.euclesia.mcarchipelago.client.gui.DescriptionScroll;
import fr.euclesia.mcarchipelago.client.hint.HintHoldTracker;
import fr.euclesia.mcarchipelago.client.render.AdvancementRenderHooks;
import fr.euclesia.mcarchipelago.client.render.HintBadge;
import fr.euclesia.mcarchipelago.client.utils.MixinTargets;
import net.minecraft.advancements.AdvancementNode;
import net.minecraft.advancements.AdvancementProgress;
import net.minecraft.advancements.DisplayInfo;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.Minecraft;
import net.minecraft.client.StringSplitter;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.Style;
import net.minecraft.util.Mth;
import net.minecraft.client.gui.screens.advancements.AdvancementWidget;
import net.minecraft.client.gui.screens.advancements.AdvancementWidgetType;
import net.minecraft.resources.Identifier;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.ItemStack;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

/**
 * Recolours each advancement tile by its Archipelago logic state: green = in logic,
 * red = out of logic, gray = completed, yellow = glitchable.
 *
 * <p>{@code extractRenderState} draws the tile's frame with a single {@code blitSprite} call. We
 * redirect that call and hand it to {@link AdvancementRenderHooks#drawFrame}, which repaints the
 * sprite in the state colour — its exact shape, bevel and shading, in another hue. The item icon is
 * drawn afterwards and is unaffected. For
 * {@link fr.euclesia.mcarchipelago.client.logic.LogicState#UNKNOWN} the frame is drawn as it comes.
 */
@Mixin(AdvancementWidget.class)
public abstract class AdvancementWidgetMixin {
    // The box drawn behind a hovered tile, in the coordinates it was drawn in, collected across the
    // two nine-slice halves of one extractHover call.
    @Unique
    private int archipelago_euclesia$boxLeft;
    @Unique
    private int archipelago_euclesia$boxTop;
    @Unique
    private int archipelago_euclesia$boxRight;
    @Unique
    private int archipelago_euclesia$boxBottom;
    @Shadow
    private AdvancementNode advancementNode;

    // The tile's offset within the tab; its screen position is the scroll origin plus this.
    @Shadow
    @Final
    private int x;
    @Shadow
    @Final
    private int y;

    @Redirect(
            method = "extractRenderState(Lnet/minecraft/client/gui/GuiGraphicsExtractor;II)V",
            at = @At(
                    value = "INVOKE",
                    target = MixinTargets.BLIT_SPRITE_BOX))
    private void archipelago_euclesia$colorFrame(GuiGraphicsExtractor graphics, RenderPipeline pipeline,
                                                 Identifier sprite, int x, int y, int width, int height) {
        AdvancementRenderHooks.drawFrame(graphics, pipeline, sprite, x, y, width, height,
                advancementNode == null ? null : advancementNode.holder().id(),
                AdvancementRenderHooks.NO_TINT);
    }

    /** Dims the tile when a tracker search is active and it doesn't match. Tile frame: 26x26 at (x+3, y). */
    @Inject(method = "extractRenderState(Lnet/minecraft/client/gui/GuiGraphicsExtractor;II)V", at = @At("RETURN"))
    private void archipelago_euclesia$searchDim(GuiGraphicsExtractor graphics, int originX, int originY,
                                                CallbackInfo ci) {
        if (fr.euclesia.mcarchipelago.client.gui.TrackerSearch.dims(advancementNode)) {
            AdvancementRenderHooks.drawSearchDim(graphics, originX + x + 3, originY + y, 26, 26);
        }
    }

    /**
     * Draw a live mob as the icon for tracker-tab tiles (kill/boss/mob-unlock). The vanilla code
     * draws the JSON item icon via {@code fakeItem}; we redirect it and render the actual entity
     * instead, falling back to the item icon for structures, the tab root, and anything that
     * can't resolve to a living entity. The hint badge goes on straight after, over frame and icon.
     */
    @Redirect(
            method = "extractRenderState(Lnet/minecraft/client/gui/GuiGraphicsExtractor;II)V",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;fakeItem(Lnet/minecraft/world/item/ItemStack;II)V"))
    private void archipelago_euclesia$trackerIcon(GuiGraphicsExtractor graphics, ItemStack icon, int x, int y) {
        Identifier id = advancementNode == null ? null : advancementNode.holder().id();
        if (!AdvancementRenderHooks.tryDrawTileIcon(graphics, id, x, y)) {
            graphics.fakeItem(icon, x, y);
        }
        AdvancementRenderHooks.drawHintBadge(graphics, id, x, y);
    }

    /**
     * A hovered tile is drawn a second time by {@code extractHover}, box, frame and icon last, which
     * would cover the badge: put it back on top of that icon.
     */
    @Redirect(
            method = MixinTargets.EXTRACT_HOVER,
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;fakeItem(Lnet/minecraft/world/item/ItemStack;II)V"))
    private void archipelago_euclesia$hoverIcon(GuiGraphicsExtractor graphics, ItemStack icon, int x, int y) {
        graphics.fakeItem(icon, x, y);
        AdvancementRenderHooks.drawHintBadge(graphics, advancementNode == null ? null : advancementNode.holder().id(), x, y);
    }

    /** No tile tooltip while the cursor is on a hint badge: the badge shows its own (see {@code HintBadge}). */
    @Inject(method = MixinTargets.EXTRACT_HOVER, at = @At("HEAD"), cancellable = true)
    private void archipelago_euclesia$yieldToBadge(CallbackInfo ci) {   // no arguments: 26.3 added one
        if (HintBadge.hovered()) {
            ci.cancel();
        }
    }

    /** Reports this tile's hover state to {@link HintHoldTracker} every frame it is tested. */
    @Inject(method = "isMouseOver(IIII)Z", at = @At("RETURN"))
    private void archipelago_euclesia$reportHover(int originX, int originY, int mouseX, int mouseY,
                                                  CallbackInfoReturnable<Boolean> cir) {
        if (advancementNode != null && cir.getReturnValueZ()) {
            HintHoldTracker.reportHover(advancementNode.holder().id());
        }
    }

    /**
     * Repaints the hovered tile's box in purple as a hint hold completes, for a tile whose progress
     * is split across two box styles: vanilla then draws the box as two nine-slice halves, which are
     * merged here into one rectangle. A tile that is wholly obtained or wholly not takes the single
     * blit in {@link #archipelago_euclesia$hoverBox} instead — the common case by far.
     *
     * <p>Either way the box is caught as it is drawn rather than recomputed: {@code extractHover}
     * runs only for the tile under the cursor, and the blit gives the exact rectangle. The indicator
     * goes on straight after, so the frame and title still draw on top of it.
     */
    @Redirect(
            method = MixinTargets.EXTRACT_HOVER,
            at = @At(
                    value = "INVOKE",
                    target = MixinTargets.BLIT_SPRITE_SLICE))
    private void archipelago_euclesia$box(GuiGraphicsExtractor graphics, RenderPipeline pipeline, Identifier sprite,
                                          int textureWidth, int textureHeight, int u, int v,
                                          int boxX, int boxY, int boxWidth, int boxHeight) {
        graphics.blitSprite(pipeline, sprite, textureWidth, textureHeight, u, v, boxX, boxY, boxWidth, boxHeight);
        if (advancementNode == null) {
            return;
        }
        if (archipelago_euclesia$boxRight == 0) {
            archipelago_euclesia$boxLeft = boxX;
            archipelago_euclesia$boxTop = boxY;
            archipelago_euclesia$boxRight = boxX + boxWidth;
            archipelago_euclesia$boxBottom = boxY + boxHeight;
        } else {
            archipelago_euclesia$boxLeft = Math.min(archipelago_euclesia$boxLeft, boxX);
            archipelago_euclesia$boxTop = Math.min(archipelago_euclesia$boxTop, boxY);
            archipelago_euclesia$boxRight = Math.max(archipelago_euclesia$boxRight, boxX + boxWidth);
            archipelago_euclesia$boxBottom = Math.max(archipelago_euclesia$boxBottom, boxY + boxHeight);
        }
        HintHoldTracker.drawHoldBox(graphics, advancementNode.holder().id(),
                archipelago_euclesia$boxLeft, archipelago_euclesia$boxTop,
                archipelago_euclesia$boxRight - archipelago_euclesia$boxLeft,
                archipelago_euclesia$boxBottom - archipelago_euclesia$boxTop);
    }

    /**
     * The whole box in one blit — how vanilla draws it whenever a tile's progress is not split. The
     * same call draws the title box and the tile frame, so the sprite is checked against the box art
     * both widget types use rather than assuming which blit is which.
     */
    @Redirect(
            method = MixinTargets.EXTRACT_HOVER,
            at = @At(
                    value = "INVOKE",
                    target = MixinTargets.BLIT_SPRITE_BOX))
    private void archipelago_euclesia$hoverBox(GuiGraphicsExtractor graphics, RenderPipeline pipeline,
                                               Identifier sprite, int boxX, int boxY, int boxWidth, int boxHeight) {
        graphics.blitSprite(pipeline, sprite, boxX, boxY, boxWidth, boxHeight);
        if (advancementNode == null || !archipelago_euclesia$isBoxSprite(sprite)) {
            return;
        }
        HintHoldTracker.drawHoldBox(graphics, advancementNode.holder().id(), boxX, boxY, boxWidth, boxHeight);
    }

    private static boolean archipelago_euclesia$isBoxSprite(Identifier sprite) {
        for (AdvancementWidgetType type : AdvancementWidgetType.values()) {
            if (type.boxSprite().equals(sprite)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Starts each frame's collection clean, so a box that moves never leaves a stale edge behind; and
     * picks the description window that fits on screen. Vanilla puts the description below the title
     * box while it ends above the tab's bottom (113), else above it, with nothing keeping it on screen.
     * The window is as many lines as fit on the roomier side, so vanilla's own choice lands there.
     * {@code top} is the window's top: the tab's area starts 18 below it.
     */
    @Inject(method = MixinTargets.EXTRACT_HOVER, at = @At("HEAD"))
    //? if >=26.3 {
    /*private void archipelago_euclesia$resetBox(GuiGraphicsExtractor graphics, int scrollX, int scrollY, float fade,
                                               int left, int top, int screenWidth, CallbackInfo ci) {
    *///?} else {
    private void archipelago_euclesia$resetBox(GuiGraphicsExtractor graphics, int scrollX, int scrollY, float fade,
                                               int left, int top, CallbackInfo ci) {
    //?}
        archipelago_euclesia$boxRight = 0;
        int boxTop = scrollY + y + (26 - (9 * titleLines.size() + 17)) / 2;  // vanilla's title box
        int below = Math.floorDiv(106 - boxTop - (9 * titleLines.size() + 17), 9);
        int above = Math.floorDiv(top + 18 + boxTop - 6, 9);
        archipelago_euclesia$window = DescriptionScroll.window(this, description, Math.max(below, above));
    }

    @Shadow
    @Final
    private List<FormattedCharSequence> titleLines;

    // ---- long descriptions scroll inside the box (DescriptionScroll) ----

    @Shadow
    @Final
    private List<FormattedCharSequence> description;
    @Shadow
    @Final
    @Mutable
    private int width;
    @Unique
    private List<FormattedCharSequence> archipelago_euclesia$window;

    // Widest the box grows to fit a description line; longer lines still wrap.
    @Unique
    private static final int ARCHIPELAGO_EUCLESIA$MAX_LINE_WIDTH = 240;

    @Shadow
    protected abstract List<FormattedText> findOptimalLines(Component text, int width);

    /**
     * A description with line breaks of its own (the logic route, a hint) keeps them, one requirement
     * per line, and the box widens to its longest line instead of wrapping everything to the title's
     * width. A plain vanilla description is wrapped as vanilla does.
     */
    @Redirect(method = "<init>", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/screens/advancements/AdvancementWidget;findOptimalLines(Lnet/minecraft/network/chat/Component;I)Ljava/util/List;"))
    private List<FormattedText> archipelago_euclesia$fitLines(AdvancementWidget widget, Component text, int width) {
        if (text.getString().indexOf('\n') < 0) {
            return findOptimalLines(text, width);
        }
        StringSplitter splitter = Minecraft.getInstance().font.getSplitter();
        float widest = 0;
        for (FormattedText line : splitter.splitLines(text, Integer.MAX_VALUE, Style.EMPTY)) {
            widest = Math.max(widest, splitter.stringWidth(line));
        }
        return splitter.splitLines(text, Math.max(width, Math.min(Mth.ceil(widest), ARCHIPELAGO_EUCLESIA$MAX_LINE_WIDTH)),
                Style.EMPTY);
    }

    /** Room for the scroll bar when the description will scroll, so it never sits on the text. */
    @Inject(method = "<init>", at = @At("RETURN"))
    private void archipelago_euclesia$scrollRoom(CallbackInfo ci) {
        if (description.size() > DescriptionScroll.VISIBLE_LINES) {
            width += 4;
        }
    }

    /** Every read of the description while hovering (box height, placement, the text) sees the window. */
    @Redirect(method = MixinTargets.EXTRACT_HOVER, at = @At(value = "FIELD", opcode = Opcodes.GETFIELD,
            target = "Lnet/minecraft/client/gui/screens/advancements/AdvancementWidget;description:Ljava/util/List;"))
    private List<FormattedCharSequence> archipelago_euclesia$windowed(AdvancementWidget widget) {
        return archipelago_euclesia$window != null ? archipelago_euclesia$window : description;
    }

    /** The bar goes on once the window's lines are drawn; text starts 5 px inside the box. */
    @Inject(method = "extractMultilineText", at = @At("RETURN"))
    private void archipelago_euclesia$scrollBar(GuiGraphicsExtractor graphics, List<FormattedCharSequence> lines,
                                                int x, int y, int color, CallbackInfo ci) {
        if (lines == archipelago_euclesia$window) {
            DescriptionScroll.drawBar(graphics, x - 5 + width, y);
        }
    }

    /**
     * Force hidden advancements to behave like visible ones. Both {@code extractRenderState}
     * (drawing the frame + icon) and {@code isMouseOver} (hover/tooltip hit-testing) bail out
     * when {@code display.isHidden()} and the advancement is not done; making that check return
     * false means hidden advancements are drawn AND hoverable (the server already sends them
     * via {@code AdvancementVisibilityEvaluatorMixin}).
     */
    @Redirect(
            method = {
                    "extractRenderState(Lnet/minecraft/client/gui/GuiGraphicsExtractor;II)V",
                    "isMouseOver(IIII)Z"
            },
            at = @At(value = "INVOKE", target = MixinTargets.DISPLAY_IS_HIDDEN))
    private boolean archipelago_euclesia$alwaysShowHidden(DisplayInfo display) {
        return !AdvancementRenderHooks.forceVisible();
    }
}
