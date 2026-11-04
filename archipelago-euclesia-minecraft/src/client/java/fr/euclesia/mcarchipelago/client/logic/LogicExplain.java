package fr.euclesia.mcarchipelago.client.logic;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Explains a location's logic state in item names, for the tile description (E1, the client-side
 * twin of {@code tools/why_rule.py}).
 *
 * <ul>
 *   <li>{@link #route}: an in-logic location's cheapest satisfied route, the items that make it green.</li>
 *   <li>{@link #missing}: an out-of-logic location's cheapest route counted by what is still missing.
 *       A missing dimension or advancement is expanded into what reaching it needs, so the answer is
 *       always items to find.</li>
 * </ul>
 *
 * <p>A requirement set maps an item to the copies needed (an advancement it leans on maps to 0);
 * {@code null} means no route at all. Bound to one {@link LogicEvaluation} snapshot, so its caches
 * stay valid until the next item or check, when the evaluation and this are rebuilt.
 */
public final class LogicExplain {
    private static final String ADVANCEMENT_PREFIX = "Advancement: ";

    private final LogicGraph graph;
    private final LogicEvaluation evaluation;
    private final Map<Integer, Map<String, Integer>> refMissing = new HashMap<>();
    private final Map<Integer, Map<String, Integer>> refRoute = new HashMap<>();
    private final Map<String, Map<String, Integer>> reachMissing = new HashMap<>();
    private final Set<Integer> resolvingRefs = new HashSet<>();
    private final Set<String> resolving = new HashSet<>();
    private static final Map<String, Integer> NONE = Map.of();

    LogicExplain(LogicGraph graph, LogicEvaluation evaluation) {
        this.graph = graph;
        this.evaluation = evaluation;
    }

    /** Labels for the items an in-logic location's route uses ("Item", "Item ×3"). */
    public List<String> route(String location) {
        LogicGraph.LocationEntry entry = graph.location(location);
        if (entry == null) {
            return List.of();
        }
        // Most specific first: the rule's own route, then the dimension's way in (often just the
        // starting dimension's unlock, true of every tile there).
        Map<String, Integer> all = new LinkedHashMap<>(route(entry.rule()));
        merge(all, regionRoute(entry.region(), new HashSet<>()));
        return labels(all, false);
    }

    /** The cheapest reached entrance chain into {@code region} (a Dimension Unlock, a portal's items). */
    private Map<String, Integer> regionRoute(String region, Set<String> visiting) {
        if (region.equals(graph.origin()) || !visiting.add(region)) {
            return NONE;
        }
        Map<String, Integer> best = null;
        for (Map.Entry<String, List<LogicGraph.Edge>> from : graph.regions().entrySet()) {
            if (!evaluation.canReachRegion(from.getKey()) || visiting.contains(from.getKey())) {
                continue;
            }
            for (LogicGraph.Edge edge : from.getValue()) {
                if (edge.to().equals(region) && edge.rule().eval(evaluation)) {
                    Map<String, Integer> part = new LinkedHashMap<>(regionRoute(from.getKey(), visiting));
                    merge(part, route(edge.rule()));
                    if (best == null || part.size() < best.size()) {
                        best = part;
                    }
                }
            }
        }
        visiting.remove(region);
        return best == null ? NONE : best;
    }

    /** Labels for what an out-of-logic location still lacks ("Item", "Item 1/3"); empty if no route. */
    public List<String> missing(String location) {
        Map<String, Integer> missing = locationMissing(location);
        return missing == null ? List.of() : labels(missing, true);
    }

    private List<String> labels(Map<String, Integer> set, boolean showHave) {
        List<String> labels = new ArrayList<>(set.size());
        set.forEach((name, count) -> {
            if (count == 0) {
                labels.add(name.startsWith(ADVANCEMENT_PREFIX) ? name.substring(ADVANCEMENT_PREFIX.length()) : name);
            } else if (count == 1) {
                labels.add(name);
            } else if (showHave) {
                labels.add(name + " " + evaluation.count(name) + "/" + count);
            } else {
                labels.add(name + " ×" + count);
            }
        });
        return labels;
    }

    // ---- missing: the cheapest route by missing leaves ----

    private Map<String, Integer> missing(RuleNode node) {
        return switch (node) {
            case RuleNode.Const c -> c.value() ? NONE : null;
            case RuleNode.Has h -> evaluation.has(h.item(), h.count()) ? NONE : Map.of(h.item(), h.count());
            case RuleNode.Region r -> evaluation.canReachRegion(r.region()) ? NONE : regionMissing(r.region());
            case RuleNode.Loc l -> evaluation.canReachLocation(l.location()) ? NONE : locationMissing(l.location());
            case RuleNode.Price p -> evaluation.canReachPrice(p.name()) ? NONE : null;  // glitch rules only
            case RuleNode.And a -> {
                Map<String, Integer> all = new LinkedHashMap<>();
                for (RuleNode child : a.children()) {
                    Map<String, Integer> part = missing(child);
                    if (part == null) {
                        yield null;
                    }
                    merge(all, part);
                }
                yield all;
            }
            case RuleNode.Or o -> {
                Map<String, Integer> best = null;
                for (RuleNode child : o.children()) {
                    Map<String, Integer> part = missing(child);
                    if (part != null && (best == null || part.size() < best.size())) {
                        best = part;
                        if (best.isEmpty()) {
                            break;
                        }
                    }
                }
                yield best;
            }
            case RuleNode.AtLeast a -> cheapest(a.n(), a.children(), this::missing);
            case RuleNode.Ref r -> memo(r.id(), refMissing, () -> missing(graph.definition(r.id())));
        };
    }

    // ponytail: results computed inside a cycle (a dimension whose entrance needs an advancement in
    // that same dimension) are cached as "no route" for the snapshot; only red explanations on such
    // cycles can come out longer than the true cheapest, never wrong colours.
    private Map<String, Integer> regionMissing(String region) {
        return reach("region:" + region, () -> {
            Map<String, Integer> best = null;
            for (Map.Entry<String, List<LogicGraph.Edge>> from : graph.regions().entrySet()) {
                for (LogicGraph.Edge edge : from.getValue()) {
                    if (!edge.to().equals(region)) {
                        continue;
                    }
                    Map<String, Integer> source = evaluation.canReachRegion(from.getKey()) ? NONE
                            : regionMissing(from.getKey());
                    Map<String, Integer> rule = source == null ? null : missing(edge.rule());
                    if (rule != null && (best == null || source.size() + rule.size() < best.size())) {
                        best = new LinkedHashMap<>(source);
                        merge(best, rule);
                    }
                }
            }
            return best;
        });
    }

    private Map<String, Integer> locationMissing(String location) {
        if (evaluation.canReachLocation(location)) {
            return NONE;
        }
        LogicGraph.LocationEntry entry = graph.location(location);
        if (entry == null) {
            return null;
        }
        return reach("loc:" + location, () -> {
            Map<String, Integer> region = evaluation.canReachRegion(entry.region()) ? NONE
                    : regionMissing(entry.region());
            Map<String, Integer> rule = region == null ? null : missing(entry.rule());
            if (rule == null) {
                return null;
            }
            Map<String, Integer> all = new LinkedHashMap<>(region);
            merge(all, rule);
            return all;
        });
    }

    private Map<String, Integer> reach(String key, java.util.function.Supplier<Map<String, Integer>> compute) {
        if (reachMissing.containsKey(key)) {
            return reachMissing.get(key);
        }
        if (!resolving.add(key)) {
            return null;
        }
        try {
            Map<String, Integer> result = compute.get();
            reachMissing.put(key, result);
            return result;
        } finally {
            resolving.remove(key);
        }
    }

    // ---- route: the cheapest satisfied route ----

    private Map<String, Integer> route(RuleNode node) {
        return switch (node) {
            case RuleNode.Const c -> NONE;
            case RuleNode.Region r -> NONE;
            case RuleNode.Price p -> NONE;
            case RuleNode.Has h -> Map.of(h.item(), h.count());
            case RuleNode.Loc l -> Map.of(l.location(), 0);
            case RuleNode.And a -> {
                // Leaves before subtrees: what this rule asks for itself (Entity Unlock: Bee) comes
                // before the shared groundwork a subtree drags in (Knowledge: Crafting Table).
                Map<String, Integer> all = new LinkedHashMap<>();
                for (RuleNode child : a.children()) {
                    if (child instanceof RuleNode.Has || child instanceof RuleNode.Loc) {
                        merge(all, route(child));
                    }
                }
                for (RuleNode child : a.children()) {
                    if (!(child instanceof RuleNode.Has || child instanceof RuleNode.Loc)) {
                        merge(all, route(child));
                    }
                }
                yield all;
            }
            case RuleNode.Or o -> {
                Map<String, Integer> best = NONE;
                boolean found = false;
                for (RuleNode child : o.children()) {
                    if (child.eval(evaluation)) {
                        Map<String, Integer> part = route(child);
                        if (!found || part.size() < best.size()) {
                            best = part;
                            found = true;
                        }
                    }
                }
                yield best;
            }
            case RuleNode.AtLeast a -> {
                List<RuleNode> satisfied = a.children().stream().filter(child -> child.eval(evaluation)).toList();
                Map<String, Integer> best = cheapest(a.n(), satisfied, this::route);
                yield best == null ? NONE : best;
            }
            case RuleNode.Ref r -> {
                Map<String, Integer> best = memo(r.id(), refRoute, () -> route(graph.definition(r.id())));
                yield best == null ? NONE : best;
            }
        };
    }

    // ---- shared ----

    /** The {@code n} smallest non-null sets among the children, merged; null if fewer than n exist. */
    private static Map<String, Integer> cheapest(int n, List<RuleNode> children,
                                                 java.util.function.Function<RuleNode, Map<String, Integer>> cost) {
        List<Map<String, Integer>> parts = new ArrayList<>();
        for (RuleNode child : children) {
            Map<String, Integer> part = cost.apply(child);
            if (part != null) {
                parts.add(part);
            }
        }
        if (parts.size() < n) {
            return null;
        }
        parts.sort(java.util.Comparator.comparingInt(Map::size));
        Map<String, Integer> all = new LinkedHashMap<>();
        for (Map<String, Integer> part : parts.subList(0, n)) {
            merge(all, part);
        }
        return all;
    }

    private Map<String, Integer> memo(int id, Map<Integer, Map<String, Integer>> cache,
                                      java.util.function.Supplier<Map<String, Integer>> compute) {
        if (cache.containsKey(id)) {
            return cache.get(id);
        }
        if (graph.definition(id) == null || !resolvingRefs.add(id)) {
            return null;
        }
        try {
            Map<String, Integer> result = compute.get();
            cache.put(id, result);
            return result;
        } finally {
            resolvingRefs.remove(id);
        }
    }

    /** Union, keeping the larger count for an item named twice. */
    private static void merge(Map<String, Integer> into, Map<String, Integer> from) {
        from.forEach((name, count) -> into.merge(name, count, Math::max));
    }
}
