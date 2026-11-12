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
    // Criteria lines shown for a tile that needs no unlock; the rest is counted on one line.
    private static final int ARCHIPELAGO_EUCLESIA$CRITERIA = 12;

    /**
     * Below a location tile's description: why it has its colour, as a checklist of its cheapest
     * route, then (red/yellow tiles) the alternatives that get around something it misses. What every
     * route shown asks for is listed once, then what each one adds under "One of:". A yellow tile
     * first shows its glitch route, under "With glitches:". A route that needs no unlock lists the
     * advancement's own criteria instead.
     * <pre>
     * Requires:
     *  ✔ Knowledge: Pickaxe Handling    (green: have)
     * One of:
     *    ✘ Entity Unlock: Parrot        (red: missing)
     *  or
     *    ✘ Knowledge: Blast Furnace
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
                archipelago_euclesia$criteria(text.append(" "), id);
            }
            archipelago_euclesia$lines(text, glitch, " ");
            if (explanation.routes().isEmpty()) {
                cir.setReturnValue(text);
                return;
            }
            text.append("\n");
        }
        List<LogicExplain.Requirement> best = explanation.routes().get(0);
        if (best.isEmpty()) {
            archipelago_euclesia$criteria(text, id);
            cir.setReturnValue(text);
            return;
        }
        List<List<LogicExplain.Requirement>> shown = new java.util.ArrayList<>(List.of(best));
        if (!explanation.inLogic()) {
            // Alternatives only when they get around something the best route is missing (one that
            // needs all of it and more adds nothing), one per set of missing requirements.
            java.util.Set<String> bestMissing = archipelago_euclesia$missing(best);
            java.util.Set<java.util.Set<String>> seen = new java.util.HashSet<>(List.of(bestMissing));
            explanation.routes().stream().skip(1)
                    .filter(route -> !archipelago_euclesia$missing(route).containsAll(bestMissing))
                    .filter(route -> seen.add(archipelago_euclesia$missing(route)))
                    .limit(ARCHIPELAGO_EUCLESIA$ALTERNATIVES)
                    .forEach(shown::add);
        }
        // The routes shown, as what all of them need, then one of what each adds.
        LogicExplain.Factored factored = LogicExplain.factor(shown);
        if (!factored.common().isEmpty()) {
            text.append(Component.translatable("gui.aem.logic.requires").withStyle(ChatFormatting.GRAY));
            archipelago_euclesia$lines(text, factored.common(), " ");
            if (!factored.oneOf().isEmpty()) {
                text.append("\n");
            }
        }
        if (!factored.oneOf().isEmpty()) {
            text.append(Component.translatable("gui.aem.logic.one_of").withStyle(ChatFormatting.GRAY));
            for (int i = 0; i < factored.oneOf().size(); i++) {
                if (i > 0) {
                    text.append(Component.literal("\n ").append(Component.translatable("gui.aem.logic.or"))
                            .withStyle(ChatFormatting.GRAY));
                }
                archipelago_euclesia$lines(text, factored.oneOf().get(i), "   ");
            }
        }
        cir.setReturnValue(text);
    }

    private static java.util.Set<String> archipelago_euclesia$missing(List<LogicExplain.Requirement> route) {
        java.util.Set<String> missing = new java.util.HashSet<>();
        route.stream().filter(r -> !r.have()).forEach(r -> missing.add(r.label()));
        return missing;
    }

    /**
     * "No unlocks needed", then the advancement's own criteria as a checklist: one line per
     * requirement, its alternatives joined with " / " and ticked when any is done. Missing ones first;
     * past {@link #ARCHIPELAGO_EUCLESIA$CRITERIA} lines, the rest is counted.
     */
    private static void archipelago_euclesia$criteria(MutableComponent text, Identifier id) {
        text.append(Component.translatable("gui.aem.logic.free").withStyle(ChatFormatting.GREEN));
        net.minecraft.client.multiplayer.ClientPacketListener connection =
                net.minecraft.client.Minecraft.getInstance().getConnection();
        net.minecraft.advancements.AdvancementHolder holder =
                connection == null ? null : connection.getAdvancements().get(id);
        if (holder == null) {
            return;
        }
        net.minecraft.advancements.AdvancementProgress progress =
                ((ClientAdvancementsAccessor) connection.getAdvancements())
                        .archipelago_euclesia$getProgress().get(holder);   // none sent for one never started
        List<String> missing = new java.util.ArrayList<>();
        List<String> done = new java.util.ArrayList<>();
        for (List<String> group : holder.value().requirements().requirements()) {
            boolean have = progress != null && group.stream().anyMatch(name -> {
                net.minecraft.advancements.CriterionProgress criterion = progress.getCriterion(name);
                return criterion != null && criterion.isDone();
            });
            (have ? done : missing).add(String.join(" / ",
                    group.stream().map(DisplayInfoDescriptionMixin::archipelago_euclesia$criterionName).toList()));
        }
        int total = missing.size() + done.size();
        for (int i = 0; i < Math.min(total, ARCHIPELAGO_EUCLESIA$CRITERIA); i++) {
            boolean have = i >= missing.size();
            archipelago_euclesia$line(text, " ", have ? done.get(i - missing.size()) : missing.get(i), have);
        }
        if (total > ARCHIPELAGO_EUCLESIA$CRITERIA) {
            text.append(Component.literal("\n ").append(Component.translatable("gui.aem.logic.more",
                    total - ARCHIPELAGO_EUCLESIA$CRITERIA)).withStyle(ChatFormatting.GRAY));
        }
    }

    /** A criterion's name: the entity's or item's name when it is one's id, else its words. */
    private static String archipelago_euclesia$criterionName(String name) {
        Identifier key = Identifier.tryParse(name);
        if (key != null && net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.containsKey(key)) {
            return net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getValue(key).getDescription().getString();
        }
        return archipelago_euclesia$itemName(name);
    }

    /**
     * The checklist: what the location asks for directly, then one block per item it needs made or
     * found, its requirements indented under it. {@code indent} starts each top line.
     * <pre>
     *  \u2714 Progressive Inventory Slot
     *  \u2718 Crying Obsidian
     *     \u2718 Structure Unlock: Bastion Remnant
     *     \u2714 Knowledge: Chest
     * </pre>
     */
    private static void archipelago_euclesia$lines(MutableComponent text, List<LogicExplain.Requirement> requirements,
                                                   String indent) {
        java.util.Map<String, List<LogicExplain.Requirement>> groups = new java.util.LinkedHashMap<>();
        for (LogicExplain.Requirement requirement : requirements) {
            if (requirement.group() == null) {
                archipelago_euclesia$line(text, indent, requirement.label(), requirement.have());
            } else {
                groups.computeIfAbsent(requirement.group(), key -> new java.util.ArrayList<>()).add(requirement);
            }
        }
        groups.forEach((item, members) -> {
            archipelago_euclesia$line(text, indent, archipelago_euclesia$itemName(item),
                    members.stream().allMatch(LogicExplain.Requirement::have));
            members.forEach(member -> archipelago_euclesia$line(text, indent + "   ", member.label(), member.have()));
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
