package fr.euclesia.mcarchipelago.client.compat.advancementsreloaded;

import fr.euclesia.mcarchipelago.client.gui.AdvancementOpener;
import fr.euclesia.mcarchipelago.client.gui.AdvancementRefresh;
import fr.euclesia.mcarchipelago.client.render.AdvancementRenderHooks;
import fr.euclesia.mcarchipelago.client.render.TrackerGrid;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.advancements.AdvancementNode;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * The Advancements Reloaded side of {@link AdvancementOpener}, of the Archipelago tab logo and of the
 * tracker grid ({@link TrackerGrid}): the equivalents of the vanilla {@code AdvancementTabMixin}.
 *
 * <p>This mod pans with {@code originX}/{@code originY}: a tile's frame is drawn at
 * {@code origin + (x + 3, y)}, 26 pixels square, under a pose translated to the tab's top-left, and
 * the tab is {@code getWidth()} by {@code getHeight()}. No scale is applied anywhere in its tree, so
 * centring is plain arithmetic. {@code move} pans an axis only while the tree is bigger than the view
 * on it ({@code - 8} across, {@code - 16} down) and clamps to the tree's edges.
 *
 * <p>Verified against Advancements Reloaded v0.13.0-26.1 to v0.15.1-26.3 ({@code AdvancementReloadedTab}).
 */
@Mixin(targets = "codes.atomys.advr.screens.AdvancementReloadedTab")
public abstract class AdvReloadedTabMixin {
    @Unique
    private static final int ARCHIPELAGO_EUCLESIA$TILE_CENTRE_X = 16;
    @Unique
    private static final int ARCHIPELAGO_EUCLESIA$TILE_CENTRE_Y = 13;

    // Values are this mod's AdvancementReloadedWidget, read through AdvReloadedWidgetAccessor.
    @Shadow
    @Final
    private Map<AdvancementHolder, Object> widgets;
    @Shadow
    @Final
    private AdvancementNode root;
    @Shadow
    @Final
    private Minecraft client;
    @Shadow
    private double originX;
    @Shadow
    private double originY;
    @Shadow
    private boolean initialized;
    @Shadow
    private int minPanX;
    @Shadow
    private int minPanY;
    @Shadow
    private int maxPanX;
    @Shadow
    private int maxPanY;

    @Shadow
    public abstract int getWidth();

    @Shadow
    public abstract int getHeight();

    @Shadow
    public abstract void move(double offsetX, double offsetY);

    /**
     * Centres the view on the tile {@link AdvancementOpener} was asked to show, the first time this
     * tab draws it. Runs after this mod's own first-draw centring (on the whole tree) and, as vanilla,
     * moves only the axes the tree is too big for onto the tile.
     */
    @Inject(method = "render(Lnet/minecraft/client/gui/GuiGraphicsExtractor;II)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;enableScissor(IIII)V"))
    private void archipelago_euclesia$focus(GuiGraphicsExtractor graphics, int x, int y, CallbackInfo ci) {
        Identifier target = AdvancementOpener.focus();
        if (target == null) {
            return;
        }
        for (Map.Entry<AdvancementHolder, Object> entry : widgets.entrySet()) {
            if (entry.getKey().id().equals(target)) {
                AdvReloadedWidgetAccessor widget = (AdvReloadedWidgetAccessor) entry.getValue();
                if (maxPanX - minPanX > getWidth() - 8) {
                    originX = getWidth() / 2.0 - widget.archipelago_euclesia$x() - ARCHIPELAGO_EUCLESIA$TILE_CENTRE_X;
                }
                if (maxPanY - minPanY > getHeight() - 16) {
                    originY = getHeight() / 2.0 - widget.archipelago_euclesia$y() - ARCHIPELAGO_EUCLESIA$TILE_CENTRE_Y;
                }
                move(0, 0);
                AdvancementOpener.focused();
                return;
            }
        }
    }

    /** The Archipelago logo on the tracker tab's button, as the vanilla {@code AdvancementTabTypeMixin}. */
    @Redirect(method = "drawIcon(Lnet/minecraft/client/gui/GuiGraphicsExtractor;)V",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;fakeItem(Lnet/minecraft/world/item/ItemStack;II)V"))
    private void archipelago_euclesia$tabLogo(GuiGraphicsExtractor graphics, ItemStack stack, int x, int y) {
        if (AdvancementRenderHooks.isTabRoot(root.holder().id())) {
            AdvancementRenderHooks.drawTabLogo(graphics, x, y);
        } else {
            graphics.fakeItem(stack, x, y);
        }
    }

    // ---- tracker tabs as a grid (TrackerGrid); the widget mixin drops the connector lines ----

    @Unique
    private List<TrackerGrid.Header> archipelago_euclesia$headers;  // null: the tab keeps its tree

    /** Re-grids after every tile this mod adds (its tree position and the pan bounds are overwritten). */
    @Inject(method = "addWidget", at = @At("RETURN"))
    private void archipelago_euclesia$grid(CallbackInfo ci) {
        List<TrackerGrid.Header> headers = new ArrayList<>();
        int height = TrackerGrid.layout(widgets.get(root.holder()), widgets.values(),
                widget -> ((AdvReloadedWidgetAccessor) widget).archipelago_euclesia$advancement().holder().id().toString(),
                (widget, x, y) -> {
                    AdvReloadedWidgetAccessor tile = (AdvReloadedWidgetAccessor) widget;
                    tile.archipelago_euclesia$setX(x);
                    tile.archipelago_euclesia$setY(y);
                },
                headers);
        archipelago_euclesia$headers = height < 0 ? null : headers;
        if (height >= 0) {
            minPanX = 0;
            minPanY = 0;
            maxPanX = TrackerGrid.WIDTH;
            maxPanY = height;
        }
    }

    /**
     * A tab rebuilt by {@link AdvancementRefresh} keeps the view its predecessor had. Otherwise a grid
     * opens at its top (this mod's top pan limit), centred across.
     */
    @Inject(method = "render(Lnet/minecraft/client/gui/GuiGraphicsExtractor;II)V", at = @At("HEAD"))
    private void archipelago_euclesia$gridScroll(GuiGraphicsExtractor graphics, int x, int y, CallbackInfo ci) {
        double[] view = AdvancementRefresh.take(root.holder().id());
        if (view != null) {
            originX = view[0];
            originY = view[1];
            initialized = true;
        }
        AdvancementRefresh.drawn(root.holder().id(), originX, originY);
        if (archipelago_euclesia$headers != null && !initialized) {
            originX = (getWidth() - TrackerGrid.WIDTH) / 2.0;
            originY = 16;
            initialized = true;
        }
    }

    /** Section headers, drawn with the tiles (same pose, same scissor). */
    @Inject(method = "render(Lnet/minecraft/client/gui/GuiGraphicsExtractor;II)V",
            at = @At(value = "INVOKE", shift = At.Shift.AFTER,
                    target = "Lcodes/atomys/advr/screens/AdvancementReloadedWidget;renderWidgets(Lnet/minecraft/client/gui/GuiGraphicsExtractor;II)V"))
    private void archipelago_euclesia$gridHeaders(GuiGraphicsExtractor graphics, int x, int y, CallbackInfo ci) {
        if (archipelago_euclesia$headers == null) {
            return;
        }
        int left = Mth.floor(originX) + 2;
        int top = Mth.floor(originY);
        for (TrackerGrid.Header header : archipelago_euclesia$headers) {
            graphics.text(client.font, header.label(), left, top + header.y(), 0xFFFFFFFF, true);
        }
    }
}
