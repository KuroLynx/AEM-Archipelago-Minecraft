package fr.euclesia.mcarchipelago.client.mixin;

import fr.euclesia.mcarchipelago.AEM;
import fr.euclesia.mcarchipelago.client.logic.LogicExplain;
import fr.euclesia.mcarchipelago.client.logic.LogicProvider;
import fr.euclesia.mcarchipelago.client.logic.LogicProviders;
import fr.euclesia.mcarchipelago.client.utils.MixinTargets;
import fr.euclesia.mcarchipelago.registry.AEMRegistries;
import fr.euclesia.mcarchipelago.registry.APTrackerRegistry;
import fr.euclesia.mcarchipelago.server.ap.ArchipelagoChatListener;
import fr.euclesia.mcarchipelago.server.ap.HintLocationListener;
import fr.euclesia.mcarchipelago.utils.AdvancementIdHolder;
import net.minecraft.ChatFormatting;
import net.minecraft.advancements.DisplayInfo;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

/**
 * Rewrites an unlock tile's description in Archipelago's terms. It names the item as AP does
 * ("Structure Unlock: Ancient City"), in AP's colour for its classification. While the item has not
 * arrived it also says where it is: once hinted, "Structure Unlock: Ancient City @ Location in Slot's
 * world" (a progressive tile shows the next copy's hint, in hint order); until then, a
 * reminder that holding the tile asks for a hint.
 *
 * <p>Hooked on the display rather than the widget so every advancement screen shows it, vanilla's
 * and the compat mods' alike. Screens read the description when they build a tile, so a hint that
 * lands while the screen is open shows the next time it is opened.
 */
@Mixin(DisplayInfo.class)
public abstract class DisplayInfoDescriptionMixin {
    @Inject(method = MixinTargets.DISPLAY_DESCRIPTION, at = @At("RETURN"), cancellable = true)
    private void archipelago_euclesia$hintLines(CallbackInfoReturnable<Component> cir) {
        Identifier id = ((AdvancementIdHolder) this).aem$advancementId();
        if (id == null) {
            return;
        }
        AEMRegistries registries = AEM.ARCHIPELAGO.client().registries();
        APTrackerRegistry.Tracker tracker = registries.apTrackers().get(id.toString());
        if (tracker == null || !APTrackerRegistry.KIND_UNLOCK.equals(tracker.kind()) || tracker.itemId() == null) {
            return;
        }
        Component base = archipelago_euclesia$apName(cir.getReturnValue(), tracker, registries);
        int received = registries.apItems().receivedCount(tracker.itemId());
        if (received >= tracker.count()) {
            cir.setReturnValue(base);
            return;
        }
        // The next copy's hint: the copies still out, oldest hint first. A progressive tile is every
        // copy at once, so it shows where the next one is and moves on as each arrives.
        List<HintLocationListener.Spot> spots = HintLocationListener.spots(tracker.itemId());
        if (spots.isEmpty()) {
            cir.setReturnValue(base.copy().append("\n").append(Component.translatable("gui.aem.hint.hold")
                    .withStyle(ChatFormatting.GRAY, ChatFormatting.ITALIC)));
            return;
        }
        HintLocationListener.Spot spot = spots.get(0);
        cir.setReturnValue(Component.translatable("gui.aem.hint.spot", base,
                Component.literal(spot.location()).withStyle(ChatFormatting.GREEN),
                Component.literal(spot.player()).withStyle(ChatFormatting.YELLOW))
                .withStyle(ChatFormatting.WHITE)); // the joining words; each argument keeps its own colour
    }

    // Alternative routes shown after the best one; long descriptions scroll (DescriptionScroll).
    private static final int ARCHIPELAGO_EUCLESIA$ALTERNATIVES = 2;

    /**
     * Below a location tile's description: why it has its colour, as a checklist of its cheapest
     * route, then (red/yellow tiles) what each alternative route would need instead.
     * <pre>
     * Requires:
     *  ✘ Entity Unlock: Parrot          (red: missing)
     *  ✔ Knowledge: Pickaxe Handling    (green: have)
     * Or instead:
     *  ✘ Knowledge: Blast Furnace
     * </pre>
     * Client render thread only: in singleplayer the integrated server encodes the same display
     * through this getter, and the lines would arrive twice.
     */
    @Inject(method = MixinTargets.DISPLAY_DESCRIPTION, at = @At("RETURN"), cancellable = true)
    private void archipelago_euclesia$logicLines(CallbackInfoReturnable<Component> cir) {
        Identifier id = ((AdvancementIdHolder) this).aem$advancementId();
        if (id == null || !net.minecraft.client.Minecraft.getInstance().isSameThread()) {
            return;
        }
        LogicProvider.Explanation explanation = LogicProviders.explain(id);
        if (explanation == null || explanation.routes().isEmpty()) {
            return;
        }
        MutableComponent text = cir.getReturnValue().copy().append("\n");
        List<LogicExplain.Requirement> best = explanation.routes().get(0);
        if (best.isEmpty()) {
            cir.setReturnValue(text.append(Component.translatable("gui.aem.logic.free").withStyle(ChatFormatting.GREEN)));
            return;
        }
        text.append(Component.translatable("gui.aem.logic.requires").withStyle(ChatFormatting.GRAY));
        best.forEach(requirement -> archipelago_euclesia$line(text, requirement));
        if (!explanation.inLogic()) {
            // Alternatives by what each would still need instead, only those that get around something
            // the best route is missing: one that needs all of it and more adds nothing.
            java.util.Set<String> bestMissing = new java.util.HashSet<>();
            best.stream().filter(r -> !r.have()).forEach(r -> bestMissing.add(r.label()));
            explanation.routes().stream().skip(1)
                    .map(route -> route.stream().filter(r -> !r.have()).toList())
                    .filter(missing -> !missing.stream().map(LogicExplain.Requirement::label).toList()
                            .containsAll(bestMissing))
                    .distinct()
                    .limit(ARCHIPELAGO_EUCLESIA$ALTERNATIVES)
                    .forEach(missing -> {
                        text.append("\n").append(Component.translatable("gui.aem.logic.or_instead")
                                .withStyle(ChatFormatting.GRAY));
                        missing.forEach(requirement -> archipelago_euclesia$line(text, requirement));
                    });
        }
        cir.setReturnValue(text);
    }

    /** One checklist line: a tick and the name in green when you have it, a cross in red when not. */
    private static void archipelago_euclesia$line(MutableComponent text, LogicExplain.Requirement requirement) {
        text.append(Component.literal("\n " + (requirement.have() ? "\u2714 " : "\u2718 ") + requirement.label())
                .withStyle(requirement.have() ? ChatFormatting.GREEN : ChatFormatting.RED));
    }

    /** The item's AP name in its AP colour, or the original description when the name is unknown. */
    private static Component archipelago_euclesia$apName(Component original, APTrackerRegistry.Tracker tracker,
                                                         AEMRegistries registries) {
        String name = registries.apItems().name(tracker.itemId()).orElse(null);
        if (name == null) {
            return original;
        }
        MutableComponent apName = Component.literal(name);
        return tracker.flags() == null ? apName : apName.withStyle(ArchipelagoChatListener.itemColor(tracker.flags()));
    }
}
