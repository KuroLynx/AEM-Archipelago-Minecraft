package fr.euclesia.mcarchipelago.client.compat.advancementsreloaded;

import fr.euclesia.mcarchipelago.client.gui.AdvancementOpener;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.client.gui.GuiGraphicsExtractor;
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
 * The Advancements Reloaded side of {@link AdvancementOpener}: centres this tab on the requested
 * tile the first time it draws it, the equivalent of the vanilla {@code AdvancementTabMixin} focus.
 *
 * <p>This mod pans with {@code originX}/{@code originY}: a tile's frame is drawn at
 * {@code origin + (x + 3, y)}, 26 pixels square, under a pose translated to the tab's top-left, and
 * the tab is {@code getWidth()} by {@code getHeight()}. No scale is applied anywhere in its tree, so
 * centring is plain arithmetic. Its own first-draw centring is skipped by marking the tab
 * initialised; {@code move(0, 0)} then clamps to the tree's edges the way dragging does.
 *
 * <p>Verified against Advancements Reloaded {@code versions/26.x} ({@code AdvancementReloadedTab}).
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
    private double originX;
    @Shadow
    private double originY;
    @Shadow
    private boolean initialized;

    @Shadow
    public abstract int getWidth();

    @Shadow
    public abstract int getHeight();

    @Shadow
    public abstract void move(double offsetX, double offsetY);

    @Inject(method = "render(Lnet/minecraft/client/gui/GuiGraphicsExtractor;II)V", at = @At("HEAD"))
    private void archipelago_euclesia$focus(GuiGraphicsExtractor graphics, int x, int y, CallbackInfo ci) {
        Identifier target = AdvancementOpener.focus();
        if (target == null) {
            return;
        }
        for (Map.Entry<AdvancementHolder, Object> entry : widgets.entrySet()) {
            if (entry.getKey().id().equals(target)) {
                AdvReloadedWidgetAccessor widget = (AdvReloadedWidgetAccessor) entry.getValue();
                originX = getWidth() / 2.0 - widget.archipelago_euclesia$x() - ARCHIPELAGO_EUCLESIA$TILE_CENTRE_X;
                originY = getHeight() / 2.0 - widget.archipelago_euclesia$y() - ARCHIPELAGO_EUCLESIA$TILE_CENTRE_Y;
                initialized = true;
                move(0, 0);
                AdvancementOpener.focused();
                return;
            }
        }
    }
}
