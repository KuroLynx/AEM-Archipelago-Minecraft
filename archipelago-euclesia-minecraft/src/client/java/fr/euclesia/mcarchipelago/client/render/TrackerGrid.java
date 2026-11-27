package fr.euclesia.mcarchipelago.client.render;

import fr.euclesia.mcarchipelago.AEM;
import fr.euclesia.mcarchipelago.client.mixin.AdvancementWidgetAccessor;
import fr.euclesia.mcarchipelago.registry.APTrackerRegistry;
import net.minecraft.client.gui.screens.advancements.AdvancementWidget;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;

/**
 * Lays a tracker tab (Kills, Entity Unlocks, Structure Unlocks, Knowledge) out as a gapless grid with
 * a header per section, instead of the tree the datapack's parent chains make.
 *
 * <p>The vanilla widgets stay: only their x/y move, so the frame repaint, icons, tooltips, glow, hint
 * hold and progress fill all keep working untouched. Order and sections come from
 * {@code slot_data["trackers"]} (trackers.py sorts it, and tags each tile with its {@code section}).
 * Slot data without sections keeps the tree. Screen-replacing mods (Better Advancements, …) never
 * reach this and keep the tree too.
 */
public final class TrackerGrid {
    public static final int COLUMNS = 8;          // what fits the vanilla 234 px content area
    public static final int CELL_W = 28;          // vanilla's column / row pitch
    public static final int CELL_H = 27;
    public static final int WIDTH = COLUMNS * CELL_W;
    private static final int HEADER_H = 12;
    private static final int SECTION_GAP = 4;
    private static final int OFF_SCREEN = -10_000;

    private static final Set<String> TABS = Set.of(APTrackerRegistry.TAB_ROOT_ID,
            APTrackerRegistry.CATEGORY_KILLS, APTrackerRegistry.CATEGORY_ENTITY_UNLOCKS,
            APTrackerRegistry.CATEGORY_STRUCTURE_UNLOCKS, APTrackerRegistry.CATEGORY_KNOWLEDGE);

    public record Header(int y, Component label) {}

    /** Moves one tile; how depends on whose widget it is (vanilla's or a compat mod's). */
    public interface Placer<W> {
        void place(W widget, int x, int y);
    }

    private TrackerGrid() {}

    /**
     * Places {@code widgets} (the tab's, {@code root} included) on the grid and fills {@code headers}.
     *
     * @return the content height, or -1 when the tab keeps vanilla's tree (not a tracker tab, or no
     *         sections in the slot data)
     */
    public static int layout(AdvancementWidget root, Collection<AdvancementWidget> widgets, List<Header> headers) {
        return layout(root, widgets, TrackerGrid::id, TrackerGrid::place, headers);
    }

    /** True when the tab rooted at {@code rootId} is laid out as a grid. */
    public static boolean applies(String rootId) {
        return TABS.contains(rootId) && AEM.ARCHIPELAGO.client().registries().apTrackers().hasSections();
    }

    /** {@link #layout(AdvancementWidget, Collection, List)} for any widget type (the Advancements Reloaded compat). */
    public static <W> int layout(W root, Collection<W> widgets, Function<W, String> id, Placer<W> placer,
                                 List<Header> headers) {
        headers.clear();
        APTrackerRegistry trackers = AEM.ARCHIPELAGO.client().registries().apTrackers();
        if (root == null || !applies(id.apply(root))) {
            return -1;
        }
        Map<String, W> byId = new LinkedHashMap<>();
        for (W widget : widgets) {
            if (widget != root) {
                byId.put(id.apply(widget), widget);
            }
        }
        List<W> order = new ArrayList<>();
        List<String> sections = new ArrayList<>();
        // The main tab's two goal tiles are not trackers: they open it, under their own header.
        for (String goal : List.of(APTrackerRegistry.GOAL_ADVANCEMENTS_ID, APTrackerRegistry.GOAL_BOSSES_ID)) {
            W widget = byId.remove(goal);
            if (widget != null) {
                order.add(widget);
                sections.add("goal");
            }
        }
        trackers.forEach((trackerId, tracker) -> {
            W widget = byId.remove(trackerId);
            if (widget != null) {
                order.add(widget);
                sections.add(tracker.section());
            }
        });
        for (W rest : byId.values()) {  // a check re-parented here: last, no header
            order.add(rest);
            sections.add(null);
        }

        int y = 0;
        int col = 0;
        for (int i = 0; i < order.size(); i++) {
            String section = sections.get(i);
            if (i == 0 || !Objects.equals(section, sections.get(i - 1))) {
                if (col > 0) {
                    y += CELL_H;
                    col = 0;
                }
                if (i > 0) {
                    y += SECTION_GAP;
                }
                if (section != null) {
                    headers.add(new Header(y + 2, Component.translatableWithFallback(
                            "gui.aem.tracker_section." + section, section)));
                    y += HEADER_H;
                }
            }
            placer.place(order.get(i), col * CELL_W, y);
            if (++col == COLUMNS) {
                col = 0;
                y += CELL_H;
            }
        }
        // The category root is the tab button; its tile would be a lone extra cell, so park it.
        placer.place(root, OFF_SCREEN, OFF_SCREEN);
        return col > 0 ? y + CELL_H : y;
    }

    private static void place(AdvancementWidget widget, int x, int y) {
        AdvancementWidgetAccessor accessor = (AdvancementWidgetAccessor) widget;
        accessor.archipelago_euclesia$setX(x);
        accessor.archipelago_euclesia$setY(y);
    }

    private static String id(AdvancementWidget widget) {
        return ((AdvancementWidgetAccessor) widget).archipelago_euclesia$getAdvancementNode().holder().id().toString();
    }
}
