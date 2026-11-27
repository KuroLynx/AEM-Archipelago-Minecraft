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
 * world" (a progressive tile shows one such line per hinted copy, in hint order); while a
 * copy is neither received nor hinted, a reminder that holding the tile asks for a hint.
 *
 * <p>Hooked on the display rather than the widget so every advancement screen shows it, vanilla's
 * and the compat mods' alike. Screens read the description when they build a tile, so a hint that
 * lands while the screen is open rebuilds its tiles ({@code AdvancementRefresh}).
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
        // One line per hinted copy still out, oldest hint first: a progressive tile is every copy at
        // once. While a copy is neither received nor hinted, the hold reminder stays under them.
        List<HintLocationListener.Spot> spots = HintLocationListener.spots(tracker.itemId());
        MutableComponent text = spots.isEmpty() ? base.copy() : Component.empty();
        for (int i = 0; i < spots.size(); i++) {
            HintLocationListener.Spot spot = spots.get(i);
            text.append(i == 0 ? "" : "\n").append(Component.translatable("gui.aem.hint.spot", base,
                    Component.literal(spot.location()).withStyle(ChatFormatting.GREEN),
                    Component.literal(spot.player()).withStyle(ChatFormatting.YELLOW))
                    .withStyle(ChatFormatting.WHITE)); // the joining words; each argument keeps its own colour
        }
        if (received + spots.size() < tracker.count()) {
            text.append("\n").append(Component.translatable("gui.aem.hint.hold")
                    .withStyle(ChatFormatting.GRAY, ChatFormatting.ITALIC));
        }
        cir.setReturnValue(text);
    }

    // Criteria lines shown for a tile that needs no unlock; the rest is counted on one line.
    private static final int ARCHIPELAGO_EUCLESIA$CRITERIA = 12;
    // The first indent level of the logic lines; each deeper level is a dark gray "| " guide.
    private static final String ARCHIPELAGO_EUCLESIA$INDENT = "  ";

    /**
     * Below a location tile's description: why it has its colour, as a checklist. A green tile shows
     * the route it uses; a red one every route kept for it, factored so what several routes share is
     * listed once (see {@link LogicExplain#factor}, laid out by {@link LogicExplain#layout}). A yellow
     * tile first shows its glitch route, when it needs anything, under "With glitches:", then its
     * strict routes. When the route in use (strict on a green tile, glitch on a yellow one) needs
     * nothing, "TODO:" in the tile's colour lists the advancement's own criteria instead.
     * <pre>
     *   \u2718 X                       (red missing, green have; a group heading's name stays white)
     *   and one of:
     *   | \u2718 A
     *   | \u2718 B
     * or
     *   \u2718 Y
     *   and one of:
     *   | \u2718 D
     *   | \u2718 C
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
        MutableComponent text = cir.getReturnValue().copy();
        boolean yellow = !explanation.glitchRoutes().isEmpty();
        List<LogicExplain.Requirement> glitch = yellow ? explanation.glitchRoutes().get(0) : List.of();
        List<List<LogicExplain.Requirement>> routes = explanation.routes();
        boolean strictEmpty = routes.isEmpty() || routes.get(0).isEmpty();
        if (yellow ? glitch.isEmpty() : explanation.inLogic() && strictEmpty) {
            // The route in use needs nothing: what is left is the advancement itself.
            archipelago_euclesia$criteria(text.append("\n"), id, yellow ? ChatFormatting.YELLOW : ChatFormatting.GREEN);
            cir.setReturnValue(text);
            return;
        }
        if (!glitch.isEmpty()) {
            // Yellow: the glitch route is the path in use, then the strict routes it gets around.
            text.append("\n").append(Component.translatable("gui.aem.logic.glitch").withStyle(ChatFormatting.YELLOW));
            archipelago_euclesia$render(text, LogicExplain.layout(LogicExplain.factor(List.of(glitch))));
        }
        if (strictEmpty) {
            cir.setReturnValue(text);
            return;
        }
        LogicExplain.Factored factored = LogicExplain.factor(explanation.inLogic() ? routes.subList(0, 1) : routes);
        if (!factored.common().isEmpty()) {
            text.append("\n").append(Component.translatable("gui.aem.logic.requires").withStyle(ChatFormatting.GRAY));
        }
        archipelago_euclesia$render(text, LogicExplain.layout(factored));
        cir.setReturnValue(text);
    }

    /** Appends laid-out lines: connectives in gray, requirements through {@link #archipelago_euclesia$line}. */
    private static void archipelago_euclesia$render(MutableComponent text, List<LogicExplain.Line> lines) {
        for (LogicExplain.Line line : lines) {
            if (line.have() == null) {
                text.append(archipelago_euclesia$indent(line.depth()))
                        .append(Component.translatable(line.text()).withStyle(ChatFormatting.GRAY));
            } else {
                archipelago_euclesia$line(text, line.depth(), line.text(), line.have(), line.heading());
            }
        }
    }

    /**
     * "TODO:" in the tile's colour, then the advancement's own criteria one level under it (just
     * "No unlocks needed" when the client does not know the advancement) as a checklist: one line per
     * requirement, its alternatives joined with " / " and ticked when any is done. Missing ones first;
     * past {@link #ARCHIPELAGO_EUCLESIA$CRITERIA} lines, the rest is counted.
     */
    private static void archipelago_euclesia$criteria(MutableComponent text, Identifier id, ChatFormatting colour) {
        net.minecraft.client.multiplayer.ClientPacketListener connection =
                net.minecraft.client.Minecraft.getInstance().getConnection();
        net.minecraft.advancements.AdvancementHolder holder =
                connection == null ? null : connection.getAdvancements().get(id);
        if (holder == null) {
            text.append(Component.translatable("gui.aem.logic.free_none").withStyle(colour));
            return;   // no criteria to list
        }
        text.append(Component.translatable("gui.aem.logic.todo").withStyle(colour));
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
            archipelago_euclesia$line(text, 1, have ? done.get(i - missing.size()) : missing.get(i), have, false);
        }
        if (total > ARCHIPELAGO_EUCLESIA$CRITERIA) {
            text.append(archipelago_euclesia$indent(1)).append(Component.translatable("gui.aem.logic.more",
                    total - ARCHIPELAGO_EUCLESIA$CRITERIA).withStyle(ChatFormatting.GRAY));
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
     * One line, {@code depth} indent levels in: a green tick and name when you have it, a red cross
     * and name when not. An item group's {@code heading} keeps its name white. A label that is an item
     * id (an item group's heading, a glitch price met, "minecraft:iron_ingot") shows the item's name.
     */
    private static void archipelago_euclesia$line(MutableComponent text, int depth, String label, boolean have,
                                                  boolean heading) {
        if (label.contains(":") && Identifier.tryParse(label) != null) {
            label = archipelago_euclesia$itemName(label);
        }
        ChatFormatting colour = have ? ChatFormatting.GREEN : ChatFormatting.RED;
        text.append(archipelago_euclesia$indent(depth))
                .append(Component.literal(have ? "\u2714" : "\u2718").withStyle(colour))
                .append(Component.literal(" " + label).withStyle(heading ? ChatFormatting.WHITE : colour));
    }

    /**
     * A new line {@code depth} levels in: a blank first level, then one dark gray "| " guide per
     * deeper level. Every level past the first is the same string, so lines at one depth line up in
     * the proportional font.
     */
    private static MutableComponent archipelago_euclesia$indent(int depth) {
        return Component.literal("\n" + (depth > 0 ? ARCHIPELAGO_EUCLESIA$INDENT : "") + "| ".repeat(Math.max(0, depth - 1)))
                .withStyle(ChatFormatting.DARK_GRAY);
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
