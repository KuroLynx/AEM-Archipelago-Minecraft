package fr.euclesia.mcarchipelago.client.logic;

import java.util.ArrayList;
import java.util.Comparator;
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
 * <p>A rule is flattened into its cheapest <em>routes</em>: sets of requirements that together
 * satisfy it, an item mapped to the copies needed (an advancement it leans on maps to 0). Routes are
 * ranked by the copies still missing, then by size, and only the best {@link #KEEP} survive each node,
 * so a rule with thousands of combinations stays a handful. A dimension or advancement not yet
 * reached is expanded into the routes that reach it, so a route always ends in items to find.
 *
 * <p>Bound to one {@link LogicEvaluation} snapshot (rankings read the received counts), so its caches
 * stay valid until the next item or check, when the evaluation and this are rebuilt.
 */
public final class LogicExplain {
    /** Routes kept per node; plenty for the best route plus a couple of alternatives. */
    private static final int KEEP = 4;
    private static final String ADVANCEMENT_PREFIX = "Advancement: ";
    private static final List<Map<String, Integer>> ALWAYS = List.of(Map.of());
    private static final List<Map<String, Integer>> NEVER = List.of();

    /** One requirement of a route, and whether the player already has it. */
    public record Requirement(String label, boolean have) {}

    private final LogicGraph graph;
    private final LogicEvaluation evaluation;
    private final Map<Integer, List<Map<String, Integer>>> refRoutes = new HashMap<>();
    private final Map<String, List<Map<String, Integer>>> reachRoutes = new HashMap<>();
    private final Set<Integer> resolvingRefs = new HashSet<>();
    private final Set<String> resolving = new HashSet<>();
    /** Bumped whenever a cycle guard cut a branch: a result computed meanwhile is partial, not cached. */
    private int cycleCuts;

    LogicExplain(LogicGraph graph, LogicEvaluation evaluation) {
        this.graph = graph;
        this.evaluation = evaluation;
    }

    /**
     * The location's cheapest routes, best first, each as labelled requirements (missing ones first).
     * Empty when no route exists; a single empty route when the location needs nothing.
     */
    public List<List<Requirement>> routes(String location) {
        LogicGraph.LocationEntry entry = graph.location(location);
        if (entry == null) {
            return List.of();
        }
        List<Map<String, Integer>> routes = product(
                evaluation.canReachRegion(entry.region()) ? ALWAYS : regionRoutes(entry.region()),
                routes(entry.rule()));
        List<List<Requirement>> out = new ArrayList<>(routes.size());
        for (Map<String, Integer> route : routes) {
            out.add(requirements(route));
        }
        return out;
    }

    private List<Requirement> requirements(Map<String, Integer> route) {
        List<Requirement> missing = new ArrayList<>();
        List<Requirement> have = new ArrayList<>();
        route.forEach((name, count) -> {
            if (count == 0) {
                String label = name.startsWith(ADVANCEMENT_PREFIX) ? name.substring(ADVANCEMENT_PREFIX.length()) : name;
                have.add(new Requirement(label, true));   // a route only names reached advancements
                return;
            }
            int received = evaluation.count(name);
            if (received >= count) {
                have.add(new Requirement(count == 1 ? name : name + " ×" + count, true));
            } else {
                missing.add(new Requirement(count == 1 ? name : name + " " + received + "/" + count, false));
            }
        });
        missing.addAll(have);
        return missing;
    }

    // ---- flattening ----

    private List<Map<String, Integer>> routes(RuleNode node) {
        return switch (node) {
            case RuleNode.Const c -> c.value() ? ALWAYS : NEVER;
            case RuleNode.Has h -> List.of(Map.of(h.item(), h.count()));
            case RuleNode.Region r -> evaluation.canReachRegion(r.region()) ? ALWAYS : regionRoutes(r.region());
            case RuleNode.Loc l -> evaluation.canReachLocation(l.location())
                    ? List.of(Map.of(l.location(), 0)) : locationRoutes(l.location());
            case RuleNode.Price p -> evaluation.canReachPrice(p.name()) ? ALWAYS : NEVER;  // glitch rules only
            case RuleNode.And a -> {
                List<Map<String, Integer>> all = ALWAYS;
                for (RuleNode child : a.children()) {
                    all = product(all, routes(child));
                    if (all.isEmpty()) {
                        break;
                    }
                }
                yield all;
            }
            case RuleNode.Or o -> {
                List<Map<String, Integer>> all = new ArrayList<>();
                for (RuleNode child : o.children()) {
                    all.addAll(routes(child));
                }
                yield prune(all);
            }
            case RuleNode.AtLeast a -> {
                // ponytail: takes the n children whose own best route is cheapest, rather than every
                // n-combination; exact for the usual "n of these items" shape.
                List<List<Map<String, Integer>>> children = new ArrayList<>();
                for (RuleNode child : a.children()) {
                    List<Map<String, Integer>> part = routes(child);
                    if (!part.isEmpty()) {
                        children.add(part);
                    }
                }
                if (children.size() < a.n()) {
                    yield NEVER;
                }
                children.sort(Comparator.comparingInt(part -> cost(part.get(0))));
                List<Map<String, Integer>> all = ALWAYS;
                for (List<Map<String, Integer>> part : children.subList(0, a.n())) {
                    all = product(all, part);
                }
                yield all;
            }
            case RuleNode.Ref r -> {
                if (refRoutes.containsKey(r.id())) {
                    yield refRoutes.get(r.id());
                }
                RuleNode definition = graph.definition(r.id());
                if (definition == null) {
                    yield NEVER;
                }
                if (!resolvingRefs.add(r.id())) {
                    cycleCuts++;
                    yield NEVER;
                }
                try {
                    int cuts = cycleCuts;
                    List<Map<String, Integer>> result = routes(definition);
                    if (cuts == cycleCuts) {
                        refRoutes.put(r.id(), result);
                    }
                    yield result;
                } finally {
                    resolvingRefs.remove(r.id());
                }
            }
        };
    }

    /**
     * Routes into each dimension not yet reached, solved once per snapshot as a fixed point: a
     * dimension's entrance can need an advancement inside another unreached one (a Nether start
     * reaches the Overworld through Nether advancements, and back), so they are refined together from
     * "no route" until a pass changes nothing, the way {@link LogicEvaluation} solves reachability.
     */
    private Map<String, List<Map<String, Integer>>> regionRoutes;

    private List<Map<String, Integer>> regionRoutes(String region) {
        if (regionRoutes == null) {
            regionRoutes = new HashMap<>();
            // ponytail: capped passes; pruning to KEEP could in theory oscillate, 8 is far past the
            // 2-3 a four-dimension graph settles in.
            for (int pass = 0; pass < 8; pass++) {
                refRoutes.clear();       // built against the previous pass's dimension routes
                reachRoutes.clear();
                Map<String, List<Map<String, Integer>>> next = new HashMap<>();
                for (Map.Entry<String, List<LogicGraph.Edge>> from : graph.regions().entrySet()) {
                    List<Map<String, Integer>> source = evaluation.canReachRegion(from.getKey()) ? ALWAYS
                            : regionRoutes.getOrDefault(from.getKey(), NEVER);
                    for (LogicGraph.Edge edge : from.getValue()) {
                        if (!evaluation.canReachRegion(edge.to()) && !source.isEmpty()) {
                            next.computeIfAbsent(edge.to(), key -> new ArrayList<>())
                                    .addAll(product(source, routes(edge.rule())));
                        }
                    }
                }
                next.replaceAll((key, routes) -> prune(routes));
                if (next.equals(regionRoutes)) {
                    break;
                }
                regionRoutes = next;
            }
            refRoutes.clear();           // the last pass may have read the routes before it
            reachRoutes.clear();
        }
        return regionRoutes.getOrDefault(region, NEVER);
    }

    private List<Map<String, Integer>> locationRoutes(String location) {
        LogicGraph.LocationEntry entry = graph.location(location);
        if (entry == null) {
            return NEVER;
        }
        return reach("loc:" + location, () -> product(
                evaluation.canReachRegion(entry.region()) ? ALWAYS : regionRoutes(entry.region()),
                routes(entry.rule())));
    }

    private List<Map<String, Integer>> reach(String key, java.util.function.Supplier<List<Map<String, Integer>>> compute) {
        if (reachRoutes.containsKey(key)) {
            return reachRoutes.get(key);
        }
        if (!resolving.add(key)) {
            cycleCuts++;
            return NEVER;
        }
        try {
            int cuts = cycleCuts;
            List<Map<String, Integer>> result = compute.get();
            if (cuts == cycleCuts) {
                reachRoutes.put(key, result);
            }
            return result;
        } finally {
            resolving.remove(key);
        }
    }

    // ---- route algebra ----

    /** Every route of {@code a} combined with every route of {@code b}, pruned. */
    private List<Map<String, Integer>> product(List<Map<String, Integer>> a, List<Map<String, Integer>> b) {
        if (a == ALWAYS) {
            return b;
        }
        if (b == ALWAYS) {
            return a;
        }
        List<Map<String, Integer>> all = new ArrayList<>(a.size() * b.size());
        for (Map<String, Integer> left : a) {
            for (Map<String, Integer> right : b) {
                Map<String, Integer> merged = new LinkedHashMap<>(left);
                right.forEach((name, count) -> merged.merge(name, count, Math::max));
                all.add(merged);
            }
        }
        return prune(all);
    }

    /** Drops routes another one covers with no more of anything, then keeps the {@link #KEEP} cheapest. */
    private List<Map<String, Integer>> prune(List<Map<String, Integer>> routes) {
        List<Map<String, Integer>> sorted = new ArrayList<>(routes);
        sorted.sort(Comparator.<Map<String, Integer>>comparingInt(this::cost).thenComparingInt(Map::size));
        List<Map<String, Integer>> kept = new ArrayList<>();
        for (Map<String, Integer> route : sorted) {
            if (kept.stream().noneMatch(other -> covers(other, route))) {
                kept.add(route);
                if (kept.size() == KEEP) {
                    break;
                }
            }
        }
        return kept;
    }

    /** Whether {@code small} asks for nothing {@code big} doesn't (so {@code big} is never better). */
    private static boolean covers(Map<String, Integer> small, Map<String, Integer> big) {
        for (Map.Entry<String, Integer> entry : small.entrySet()) {
            Integer count = big.get(entry.getKey());
            if (count == null || count < entry.getValue()) {
                return false;
            }
        }
        return true;
    }

    /** Copies still missing for a route. */
    private int cost(Map<String, Integer> route) {
        int missing = 0;
        for (Map.Entry<String, Integer> entry : route.entrySet()) {
            if (entry.getValue() > 0) {
                missing += Math.max(0, entry.getValue() - evaluation.count(entry.getKey()));
            }
        }
        return missing;
    }
}
