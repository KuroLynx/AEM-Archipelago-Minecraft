package fr.euclesia.mcarchipelago.client.compat.advancementsreloaded;

//? if >=26.3 {
/*import com.mojang.renderpearl.api.pipeline.RenderPipeline;
*///?} else {
import com.mojang.blaze3d.pipeline.RenderPipeline;
//?}
import fr.euclesia.mcarchipelago.client.gui.DescriptionScroll;
import fr.euclesia.mcarchipelago.client.hint.HintHoldTracker;
import fr.euclesia.mcarchipelago.client.render.AdvancementRenderHooks;
import fr.euclesia.mcarchipelago.client.render.HintBadge;
import fr.euclesia.mcarchipelago.client.render.TrackerGrid;
import fr.euclesia.mcarchipelago.client.utils.MixinTargets;
import net.minecraft.advancements.AdvancementNode;
import net.minecraft.advancements.DisplayInfo;
import net.minecraft.client.Minecraft;
import net.minecraft.client.StringSplitter;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.Identifier;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

/**
 * The Advancements Reloaded ({@code codes.atomys.advr}) equivalent of the vanilla
 * {@code AdvancementWidgetMixin} — same {@link AdvancementRenderHooks}/{@link HintHoldTracker}
 * calls, different call sites, since that mod fully reimplements tile rendering instead of using
 * vanilla's {@code AdvancementWidget}. Only active while Advancements Reloaded is loaded (see
 * {@link AdvReloadedMixinPlugin}).
 *
 * <p>Verified against Advancements Reloaded {@code versions/26.x}
 * ({@code AdvancementReloadedWidget.renderWidgets}/{@code drawTooltip}). This config's
 * {@code defaultRequire} is 0, so if a future release of that mod renames these members, these
 * injectors simply stop applying rather than crashing the game.
 */
@Mixin(targets = "codes.atomys.advr.screens.AdvancementReloadedWidget")
public abstract class AdvReloadedWidgetMixin {
    @Shadow
    private AdvancementNode advancement;

    // The box drawn behind this tile, in the coordinates it was drawn in, collected across the two
    // nine-slice halves of one drawTooltip call so the indicator can be laid inside all of it.
    @Unique
    private int archipelago_euclesia$boxLeft;
    @Unique
    private int archipelago_euclesia$boxTop;
    @Unique
    private int archipelago_euclesia$boxRight;
    @Unique
    private int archipelago_euclesia$boxBottom;

    @Redirect(
            method = "renderWidgets(Lnet/minecraft/client/gui/GuiGraphicsExtractor;II)V",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;fakeItem(Lnet/minecraft/world/item/ItemStack;II)V"))
    private void archipelago_euclesia$icon(GuiGraphicsExtractor graphics, ItemStack stack, int x, int y) {
        Identifier id = advancement == null ? null : advancement.holder().id();
        if (id == null || !AdvancementRenderHooks.tryDrawTileIcon(graphics, id, x, y)) {
            graphics.fakeItem(stack, x, y);
        }
        AdvancementRenderHooks.drawHintBadge(graphics, id, x, y);
    }

    /**
     * {@code drawTooltip} draws the hovered tile again, icon last, over the badge: put it back on top.
     * The icon is drawn there as this mod draws it, as before.
     */
    @Redirect(
            method = "drawTooltip(Lnet/minecraft/client/gui/GuiGraphicsExtractor;IIFII)V",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;fakeItem(Lnet/minecraft/world/item/ItemStack;II)V"))
    private void archipelago_euclesia$hoverIcon(GuiGraphicsExtractor graphics, ItemStack stack, int x, int y) {
        graphics.fakeItem(stack, x, y);
        AdvancementRenderHooks.drawHintBadge(graphics, advancement == null ? null : advancement.holder().id(), x, y);
    }

    /**
     * No tile tooltip while the cursor is on a hint badge: the badge shows its own (see {@code HintBadge}).
     * The tile is still hovered, so report it here: the box redirect below, the usual report, never runs then.
     */
    @Inject(method = "drawTooltip(Lnet/minecraft/client/gui/GuiGraphicsExtractor;IIFII)V", at = @At("HEAD"),
            cancellable = true)
    private void archipelago_euclesia$yieldToBadge(GuiGraphicsExtractor graphics, int originX, int originY,
                                                  float alpha, int tabScreenX, int tabScreenY, CallbackInfo ci) {
        if (HintBadge.hovered()) {
            if (advancement != null) {
                HintHoldTracker.reportHover(advancement.holder().id());
            }
            ci.cancel();
        }
    }

    @Redirect(
            method = "renderWidgets(Lnet/minecraft/client/gui/GuiGraphicsExtractor;II)V",
            at = @At(
                    value = "INVOKE",
                    target = MixinTargets.BLIT_SPRITE_BOX))
    private void archipelago_euclesia$frame(GuiGraphicsExtractor graphics, RenderPipeline pipeline,
                                            Identifier sprite, int x, int y, int width, int height) {
        Identifier id = advancement == null ? null : advancement.holder().id();
        AdvancementRenderHooks.drawFrame(graphics, pipeline, sprite, x, y, width, height,
                id, AdvancementRenderHooks.NO_TINT);
    }

    /**
     * Reports this tile's hover state, and collects the rectangle to show it on, from the box this
     * mod draws behind a tile — caught as it is drawn rather than recomputed.
     *
     * <p>{@code drawTooltip} runs only for the tile {@code shouldRender} said the cursor is on, so
     * being called at all IS the hover, and the blit gives the exact rectangle: no mirroring of how
     * wide the box is or which side of the icon it flipped to. It is the only user of this
     * nine-argument overload in the method (the description box and the icon frame take the
     * six-argument one), and it draws the box in two nine-slice halves, which are merged here.
     */
    @Redirect(
            method = "drawTooltip(Lnet/minecraft/client/gui/GuiGraphicsExtractor;IIFII)V",
            at = @At(
                    value = "INVOKE",
                    target = MixinTargets.BLIT_SPRITE_SLICE))
    private void archipelago_euclesia$box(GuiGraphicsExtractor graphics, RenderPipeline pipeline, Identifier sprite,
                                          int textureWidth, int textureHeight, int u, int v,
                                          int x, int y, int width, int height) {
        graphics.blitSprite(pipeline, sprite, textureWidth, textureHeight, u, v, x, y, width, height);
        if (advancement == null) {
            return;
        }
        if (archipelago_euclesia$boxRight == 0) {
            archipelago_euclesia$boxLeft = x;
            archipelago_euclesia$boxTop = y;
            archipelago_euclesia$boxRight = x + width;
            archipelago_euclesia$boxBottom = y + height;
        } else {
            archipelago_euclesia$boxLeft = Math.min(archipelago_euclesia$boxLeft, x);
            archipelago_euclesia$boxTop = Math.min(archipelago_euclesia$boxTop, y);
            archipelago_euclesia$boxRight = Math.max(archipelago_euclesia$boxRight, x + width);
            archipelago_euclesia$boxBottom = Math.max(archipelago_euclesia$boxBottom, y + height);
        }
        HintHoldTracker.reportHover(advancement.holder().id());

        // Straight after the box and over it, so the title and icon still go on top. Redrawn for
        // each half of the nine-slice: the last one covers the whole box, and being opaque, the
        // earlier one it paints over is replaced rather than doubled up.
        HintHoldTracker.drawHoldBox(graphics, advancement.holder().id(),
                archipelago_euclesia$boxLeft, archipelago_euclesia$boxTop,
                archipelago_euclesia$boxRight - archipelago_euclesia$boxLeft,
                archipelago_euclesia$boxBottom - archipelago_euclesia$boxTop);
    }

    /** Starts each frame's collection clean, so a box that moves or changes size never leaves a
     * stale edge behind in the accumulated rectangle. */
    @Inject(method = "drawTooltip(Lnet/minecraft/client/gui/GuiGraphicsExtractor;IIFII)V", at = @At("HEAD"))
    private void archipelago_euclesia$resetBox(GuiGraphicsExtractor graphics, int originX, int originY,
                                               float alpha, int tabScreenX, int tabScreenY,
                                               CallbackInfo ci) {
        archipelago_euclesia$boxRight = 0;
        archipelago_euclesia$tileTop = originY + y;
        // This mod puts the description below the tile while it ends above the tab's bottom (113),
        // else above it (box top = tile top - 6 - 9 per line), with nothing keeping it on screen. The
        // window is as many lines as fit on the roomier side, so its own choice lands there.
        int below = Math.floorDiv(80 - archipelago_euclesia$tileTop, 9);
        int above = Math.floorDiv(tabScreenY + archipelago_euclesia$tileTop - 6, 9);
        archipelago_euclesia$window = DescriptionScroll.window(this, description, Math.max(below, above));
    }

    // ---- long descriptions: widen to the longest line, scroll inside the box (DescriptionScroll) ----

    @Shadow
    @Final
    private List<FormattedCharSequence> description;
    @Shadow
    @Final
    @Mutable
    private int width;
    @Shadow
    @Final
    private int y;
    @Unique
    private List<FormattedCharSequence> archipelago_euclesia$window;
    @Unique
    private int archipelago_euclesia$tileTop;

    // Widest the box grows to fit a description line; longer lines still wrap. Same as vanilla.
    @Unique
    private static final int ARCHIPELAGO_EUCLESIA$MAX_LINE_WIDTH = 240;
    @Unique
    private static final Identifier ARCHIPELAGO_EUCLESIA$TITLE_BOX =
            Identifier.withDefaultNamespace("advancements/title_box");

    /**
     * A description with line breaks of its own (the logic route, a hint) widens the box to its
     * longest line, as the vanilla {@code AdvancementWidgetMixin} fitLines does; this mod's own wrap
     * then keeps those lines. A plain description is wrapped as this mod does.
     */
    @ModifyArg(method = "<init>", at = @At(value = "INVOKE",
            target = "Lcodes/atomys/advr/screens/AdvancementReloadedWidget;wrapDescription(Lnet/minecraft/network/chat/Component;I)Ljava/util/List;"),
            index = 1)
    private int archipelago_euclesia$fitWidth(Component text, int width) {
        if (text.getString().indexOf('\n') < 0) {
            return width;
        }
        StringSplitter splitter = Minecraft.getInstance().font.getSplitter();
        float widest = 0;
        for (FormattedText line : splitter.splitLines(text, Integer.MAX_VALUE, Style.EMPTY)) {
            widest = Math.max(widest, splitter.stringWidth(line));
        }
        return Math.max(width, Math.min(Mth.ceil(widest), ARCHIPELAGO_EUCLESIA$MAX_LINE_WIDTH));
    }

    /** Room for the scroll bar when the description will scroll, so it never sits on the text. */
    @Inject(method = "<init>", at = @At("RETURN"))
    private void archipelago_euclesia$scrollRoom(CallbackInfo ci) {
        if (description.size() > DescriptionScroll.VISIBLE_LINES) {
            width += 4;
        }
    }

    /** Every read of the description in the tooltip (box height, placement, the text) sees the window. */
    @Redirect(method = "drawTooltip(Lnet/minecraft/client/gui/GuiGraphicsExtractor;IIFII)V",
            at = @At(value = "FIELD", opcode = Opcodes.GETFIELD,
                    target = "Lcodes/atomys/advr/screens/AdvancementReloadedWidget;description:Ljava/util/List;"))
    private List<FormattedCharSequence> archipelago_euclesia$windowed(@Coerce Object widget) {
        return archipelago_euclesia$window != null ? archipelago_euclesia$window : description;
    }

    /**
     * The scroll bar on the description box's right edge, drawn with the box (nothing else covers that
     * edge). The box sits below the tile, lines from 26 px down, or above it, lines from 7 px into it.
     * The tile frame takes this same overload, so the sprite says which blit is the box.
     */
    @Redirect(method = "drawTooltip(Lnet/minecraft/client/gui/GuiGraphicsExtractor;IIFII)V",
            at = @At(value = "INVOKE", target = MixinTargets.BLIT_SPRITE_BOX))
    private void archipelago_euclesia$scrollBar(GuiGraphicsExtractor graphics, RenderPipeline pipeline,
                                                Identifier sprite, int x, int y, int width, int height) {
        graphics.blitSprite(pipeline, sprite, x, y, width, height);
        if (ARCHIPELAGO_EUCLESIA$TITLE_BOX.equals(sprite)) {
            DescriptionScroll.drawBar(graphics, x + width, y == archipelago_euclesia$tileTop ? y + 26 : y + 7);
        }
    }

    /**
     * Hidden advancements behave like visible ones, as in the vanilla {@code AdvancementWidgetMixin}
     * alwaysShowHidden: {@code renderWidgets} draws them, and {@code shouldRender} (which gates the
     * tooltip and the click) lets them be hovered.
     */
    @Redirect(
            method = {
                    "renderWidgets(Lnet/minecraft/client/gui/GuiGraphicsExtractor;II)V",
                    "shouldRender(IIII)Z"
            },
            at = @At(value = "INVOKE", target = MixinTargets.DISPLAY_IS_HIDDEN))
    private boolean archipelago_euclesia$alwaysShowHidden(DisplayInfo display) {
        return !AdvancementRenderHooks.forceVisible();
    }

    /** No connector lines on a tracker grid tab (see {@code AdvReloadedTabMixin}). */
    @Inject(method = "renderLines(Lnet/minecraft/client/gui/GuiGraphicsExtractor;IIZ)V", at = @At("HEAD"),
            cancellable = true)
    private void archipelago_euclesia$gridLines(GuiGraphicsExtractor graphics, int x, int y, boolean border,
                                                CallbackInfo ci) {
        if (advancement != null && TrackerGrid.applies(advancement.root().holder().id().toString())) {
            ci.cancel();
        }
    }
}
