package fr.euclesia.mcarchipelago.client.mixin;

import fr.euclesia.mcarchipelago.AEM;
import fr.euclesia.mcarchipelago.client.gui.DescriptionScroll;
import fr.euclesia.mcarchipelago.client.gui.TrackerSearch;
import fr.euclesia.mcarchipelago.client.hint.HintHoldTracker;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.advancements.AdvancementNode;
import net.minecraft.client.Minecraft;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.advancements.AdvancementTab;
import net.minecraft.client.gui.screens.advancements.AdvancementTabType;
import net.minecraft.client.gui.screens.advancements.AdvancementsScreen;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Drives {@link HintHoldTracker} once per frame in the vanilla advancement screen: advances or
 * fires the currently held tile's hint timer, after the screen has finished its own drawing (the
 * indicator itself is drawn by whoever draws the tile, in that tile's own coordinates). The Advancements Reloaded compat adapter has the equivalent
 * inject for its own screen ({@code AdvReloadedScreenMixin}).
 */
@Mixin(AdvancementsScreen.class)
public abstract class AdvancementsScreenMixin {
    private static final String CREATE_TAB = "Lnet/minecraft/client/gui/screens/advancements/AdvancementTab;create("
            + "Lnet/minecraft/client/Minecraft;Lnet/minecraft/client/gui/screens/advancements/AdvancementsScreen;I"
            + "Lnet/minecraft/advancements/AdvancementNode;)Lnet/minecraft/client/gui/screens/advancements/AdvancementTab;";

    @Shadow @Final private Map<AdvancementHolder, AdvancementTab> tabs;

    @Inject(method = "extractRenderState(Lnet/minecraft/client/gui/GuiGraphicsExtractor;IIF)V", at = @At("RETURN"))
    private void archipelago_euclesia$tickHint(GuiGraphicsExtractor graphics, int mouseX, int mouseY,
                                               float partialTick, CallbackInfo ci) {
        HintHoldTracker.tick();
    }

    @Inject(method = "extractRenderState(Lnet/minecraft/client/gui/GuiGraphicsExtractor;IIF)V", at = @At("HEAD"))
    private void archipelago_euclesia$scrollFrame(GuiGraphicsExtractor graphics, int mouseX, int mouseY,
                                                  float partialTick, CallbackInfo ci) {
        DescriptionScroll.frameStart();
    }

    /** The tracker search box, over the window and under the tile tooltips (TrackerSearch#drawOverWindow). */
    //? if >=26.2 {
    /*@Inject(method = "extractRenderState(Lnet/minecraft/client/gui/GuiGraphicsExtractor;IIF)V", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/screens/advancements/AdvancementsScreen;extractTooltips(Lnet/minecraft/client/gui/GuiGraphicsExtractor;II)V"))
    *///?} else {
    @Inject(method = "extractRenderState(Lnet/minecraft/client/gui/GuiGraphicsExtractor;IIF)V", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/screens/advancements/AdvancementsScreen;extractTooltips(Lnet/minecraft/client/gui/GuiGraphicsExtractor;IIII)V"))
    //?}
    private void archipelago_euclesia$searchBox(GuiGraphicsExtractor graphics, int mouseX, int mouseY,
                                                float partialTick, CallbackInfo ci) {
        TrackerSearch.drawOverWindow(graphics, mouseX, mouseY, partialTick);
    }

    /** The wheel scrolls a hovered tile's long description before it scrolls the tab. */
    @Inject(method = "mouseScrolled(DDDD)Z", at = @At("HEAD"), cancellable = true)
    private void archipelago_euclesia$scrollDescription(double mouseX, double mouseY, double scrollX, double scrollY,
                                                        CallbackInfoReturnable<Boolean> cir) {
        if (DescriptionScroll.scroll(scrollY)) {
            cir.setReturnValue(true);
        }
    }

    /** Keys go to the tracker search box while it has focus (TrackerSearch#consumesKey). */
    @Inject(method = "keyPressed(Lnet/minecraft/client/input/KeyEvent;)Z", at = @At("HEAD"), cancellable = true)
    private void archipelago_euclesia$searchKeys(KeyEvent event, CallbackInfoReturnable<Boolean> cir) {
        if (TrackerSearch.consumesKey(event)) {
            cir.setReturnValue(TrackerSearch.keyPressed(event));
        }
    }

    // ---- Archipelago tabs first ----
    // Vanilla gives each tab the next free slot as its root arrives, so roots that arrive later (the
    // tracker tabs after connect) land last, and past the last slot they get no tab at all. The
    // tabs are put back in order after every add (aem roots first, the rest after, each group as
    // vanilla added it), with the slot-moving fields opened by aem.accesswidener.

    // 26.3 rebuilds every tab on each update instead of adding roots one by one.
    //? if >=26.3 {
    /*@ModifyArg(method = "onAdvancementsUpdated()V", at = @At(value = "INVOKE", target = CREATE_TAB), index = 2)
    private int archipelago_euclesia$apTabSlot(Minecraft minecraft, AdvancementsScreen screen, int slot,
                                               AdvancementNode root) {
        return archipelago_euclesia$isAp(root.holder()) ? 0 : slot;
    }

    @Inject(method = "onAdvancementsUpdated()V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/advancements/AdvancementTree;tasks()Ljava/lang/Iterable;"))
    private void archipelago_euclesia$apTabsFirst(CallbackInfo ci) {
        archipelago_euclesia$apTabsFirst();
    }
    *///?} else {
    @ModifyArg(method = "onAddAdvancementRoot(Lnet/minecraft/advancements/AdvancementNode;)V",
            at = @At(value = "INVOKE", target = CREATE_TAB), index = 2)
    private int archipelago_euclesia$apTabSlot(Minecraft minecraft, AdvancementsScreen screen, int slot,
                                               AdvancementNode root) {
        return archipelago_euclesia$isAp(root.holder()) ? 0 : slot;
    }

    @Inject(method = "onAddAdvancementRoot(Lnet/minecraft/advancements/AdvancementNode;)V", at = @At("RETURN"))
    private void archipelago_euclesia$apTabsFirst(AdvancementNode root, CallbackInfo ci) {
        archipelago_euclesia$apTabsFirst();
    }
    //?}

    @Unique
    private static boolean archipelago_euclesia$isAp(AdvancementHolder root) {
        return AEM.MOD_ID.equals(root.id().getNamespace());
    }

    /**
     * The slot-0 create above made sure an aem root got a tab; this gives every tab its real slot.
     * <p>
     * Known limitation (26.1.2 / 26.2 only, accepted): when every tab slot is full and an aem root arrives
     * while the screen is open, the last non-AP tab is dropped. If that tab was the selected one, its page
     * stays shown with no tab button until the screen is reopened. 26.3 is not affected:
     * onAdvancementsUpdated re-picks selectedTab after the rebuild. Fix if needed: after the reorder,
     * select the first tab when selectedTab is no longer in tabs.
     */
    @Unique
    private void archipelago_euclesia$apTabsFirst() {
        Map<AdvancementHolder, AdvancementTab> order = new LinkedHashMap<>();
        tabs.forEach((root, tab) -> {
            if (archipelago_euclesia$isAp(root)) {
                order.put(root, tab);
            }
        });
        tabs.forEach(order::putIfAbsent);
        tabs.clear();
        int slot = 0;
        for (Map.Entry<AdvancementHolder, AdvancementTab> entry : order.entrySet()) {
            if (archipelago_euclesia$place(entry.getValue(), slot++)) {
                tabs.put(entry.getKey(), entry.getValue());
            }
        }
    }

    /**
     * AdvancementTab.create's slot walk: slot n is the n-th place over the tab types in order.
     * Returns false past the last place, and the caller drops that tab, as vanilla does.
     */
    @Unique
    private static boolean archipelago_euclesia$place(AdvancementTab tab, int slot) {
        for (AdvancementTabType type : AdvancementTabType.values()) {
            if (slot < type.getMax()) {
                tab.type = type;
                tab.index = slot;
                return true;
            }
            slot -= type.getMax();
        }
        return false;
    }
}
