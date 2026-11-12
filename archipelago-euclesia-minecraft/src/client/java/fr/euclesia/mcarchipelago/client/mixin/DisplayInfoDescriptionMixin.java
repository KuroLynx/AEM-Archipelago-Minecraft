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
     * route, then (red/yellow tiles) what each alternative route would need instead. A yellow tile
     * first shows its glitch route, under "With glitches:".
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
        if (explanation == null || explanation.routes().isEmpty() && explanation.glitchRoutes().isEmpty()) {
            return;
        }
        MutableComponent text = cir.getReturnValue().copy().append("\n");
        if (!explanation.glitchRoutes().isEmpty()) {
            // Yellow: the glitch route is the path in use, then the strict route it gets around.
            text.append(Component.translatable("gui.aem.logic.glitch").withStyle(ChatFormatting.YELLOW));
            List<LogicExplain.Requirement> glitch = explanation.glitchRoutes().get(0);
            if (glitch.isEmpty()) {
                text.append(" ").append(Component.translatable("gui.aem.logic.free").withStyle(ChatFormatting.GREEN));
            }
            archipelago_euclesia$lines(text, glitch);
            if (explanation.routes().isEmpty()) {
                cir.setReturnValue(text);
                return;
            }
            text.append("\n");
        }
        List<LogicExplain.Requirement> best = explanation.routes().get(0);
        if (best.isEmpty()) {
            cir.setReturnValue(text.append(Component.translatable("gui.aem.logic.free").withStyle(ChatFormatting.GREEN)));
            return;
        }
        text.append(Component.translatable("gui.aem.logic.requires").withStyle(ChatFormatting.GRAY));
        archipelago_euclesia$lines(text, best);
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
                        archipelago_euclesia$lines(text, missing);
                    });
        }
        cir.setReturnValue(text);
    }

    /**
     * The checklist: what the location asks for directly, then one block per item it needs made or
     * found, its requirements indented under it.
     * <pre>
     *  \u2714 Progressive Inventory Slot
     *  \u2718 Crying Obsidian
     *     \u2718 Structure Unlock: Bastion Remnant
     *     \u2714 Knowledge: Chest
     * </pre>
     */
    private static void archipelago_euclesia$lines(MutableComponent text, List<LogicExplain.Requirement> requirements) {
        java.util.Map<String, List<LogicExplain.Requirement>> groups = new java.util.LinkedHashMap<>();
        for (LogicExplain.Requirement requirement : requirements) {
            if (requirement.group() == null) {
                archipelago_euclesia$line(text, " ", requirement.label(), requirement.have());
            } else {
                groups.computeIfAbsent(requirement.group(), key -> new java.util.ArrayList<>()).add(requirement);
            }
        }
        groups.forEach((item, members) -> {
            archipelago_euclesia$line(text, " ", archipelago_euclesia$itemName(item),
                    members.stream().allMatch(LogicExplain.Requirement::have));
            members.forEach(member -> archipelago_euclesia$line(text, "    ", member.label(), member.have()));
        });
    }

    /**
     * One line: a tick and the name in green when you have it, a cross in red when not. A label that
     * is an item id (a glitch price met, "minecraft:iron_ingot") shows the item's name.
     */
    private static void archipelago_euclesia$line(MutableComponent text, String indent, String label, boolean have) {
        if (label.contains(":") && Identifier.tryParse(label) != null) {
            label = archipelago_euclesia$itemName(label);
        }
        text.append(Component.literal("\n" + indent + (have ? "\u2714 " : "\u2718 ") + label)
                .withStyle(have ? ChatFormatting.GREEN : ChatFormatting.RED));
    }

    /** An item's name in the player's language, from its id ("minecraft:crying_obsidian"). */
    private static String archipelago_euclesia$itemName(String id) {
        Identifier identifier = Identifier.tryParse(id);
        net.minecraft.world.item.Item item = identifier == null ? null
                : net.minecraft.core.registries.BuiltInRegistries.ITEM.getValue(identifier);
        if (item == null || item == net.minecraft.world.item.Items.AIR) {
            return id.substring(id.indexOf(':') + 1).replace('_', ' ');
        }
        return item.getDefaultInstance().getHoverName().getString();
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
