package fr.euclesia.mcarchipelago.client.compat.advancementsreloaded;

import fr.euclesia.mcarchipelago.AEM;
import fr.euclesia.mcarchipelago.client.gui.DescriptionScroll;
import fr.euclesia.mcarchipelago.client.hint.HintHoldTracker;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.ArrayList;
import java.util.List;

/**
 * Drives {@link HintHoldTracker} and {@link DescriptionScroll} once per frame inside the Advancements
 * Reloaded screen, and puts the Archipelago tabs first: the equivalents of the vanilla
 * {@code AdvancementsScreenMixin}. Only active while Advancements Reloaded is loaded (see
 * {@link AdvReloadedMixinPlugin}).
 *
 * <p>Verified against Advancements Reloaded v0.13.0-26.1 to v0.15.1-26.3 ({@code AdvancementReloadedScreen}).
 */
@Mixin(targets = "codes.atomys.advr.screens.AdvancementReloadedScreen")
public abstract class AdvReloadedScreenMixin {
    private static final String CREATE_TAB = "Lcodes/atomys/advr/screens/AdvancementReloadedTab;create("
            + "Lnet/minecraft/client/Minecraft;Lcodes/atomys/advr/screens/AdvancementReloadedScreen;I"
            + "Lnet/minecraft/advancements/AdvancementNode;)Lcodes/atomys/advr/screens/AdvancementReloadedTab;";

    @Inject(method = "extractRenderState(Lnet/minecraft/client/gui/GuiGraphicsExtractor;IIF)V", at = @At("RETURN"))
    private void archipelago_euclesia$tickHint(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta,
                                               CallbackInfo ci) {
        HintHoldTracker.tick();
    }

    @Inject(method = "extractRenderState(Lnet/minecraft/client/gui/GuiGraphicsExtractor;IIF)V", at = @At("HEAD"))
    private void archipelago_euclesia$scrollFrame(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta,
                                                  CallbackInfo ci) {
        DescriptionScroll.frameStart();
    }

    /** The wheel scrolls a hovered tile's long description before it pans the tree. */
    @Inject(method = "mouseScrolled(DDDD)Z", at = @At("HEAD"), cancellable = true)
    private void archipelago_euclesia$scrollDescription(double mouseX, double mouseY, double scrollX, double scrollY,
                                                        CallbackInfoReturnable<Boolean> cir) {
        if (DescriptionScroll.scroll(scrollY)) {
            cir.setReturnValue(true);
        }
    }

    // ---- Archipelago tabs first ----
    // This mod gives each new root the next free slot and returns no tab past the last one, then
    // re-sorts every tab (alphabetically by default) through applyTabOrder. Every root is created at
    // slot 0 so a late aem root still gets a tab; applyTabOrder then gets the aem tabs first and drops
    // what is past the last slot, as vanilla does.

    // 26.3 rebuilds every tab on each update instead of adding roots one by one.
    //? if >=26.3 {
    /*@ModifyArg(method = "onAdvancementsUpdated()V", at = @At(value = "INVOKE", target = CREATE_TAB), index = 2)
    *///?} else {
    @ModifyArg(method = {"onRootAdded(Lnet/minecraft/advancements/AdvancementNode;)V",
            "onAddAdvancementRoot(Lnet/minecraft/advancements/AdvancementNode;)V"},
            at = @At(value = "INVOKE", target = CREATE_TAB), index = 2)
    //?}
    private int archipelago_euclesia$anySlot(int slot) {
        return 0;
    }

    @Inject(method = "applyTabOrder(Ljava/util/List;)V", at = @At("HEAD"))
    private void archipelago_euclesia$apTabsFirst(List<Object> sortedTabs, CallbackInfo ci) {
        List<Object> order = new ArrayList<>(sortedTabs.size());
        for (Object tab : sortedTabs) {
            if (archipelago_euclesia$isAp(tab)) {
                order.add(tab);
            }
        }
        for (Object tab : sortedTabs) {
            if (!archipelago_euclesia$isAp(tab)) {
                order.add(tab);
            }
        }
        int slots = archipelago_euclesia$slots();
        sortedTabs.clear();
        sortedTabs.addAll(order.size() > slots ? order.subList(0, slots) : order);
    }

    @Unique
    private static boolean archipelago_euclesia$isAp(Object tab) {
        return AEM.MOD_ID.equals(((AdvReloadedTabAccessor) tab).archipelago_euclesia$root().holder().id().getNamespace());
    }

    /** This mod's tab slots, from its config (read each time: the player can change it in game). */
    @Unique
    private static int archipelago_euclesia$slots() {
        try {
            Class<?> config = Class.forName("codes.atomys.advr.config.Configuration");
            return config.getField("aboveWidgetLimit").getInt(null) + config.getField("belowWidgetLimit").getInt(null);
        } catch (ReflectiveOperationException e) {
            return Integer.MAX_VALUE;
        }
    }
}
