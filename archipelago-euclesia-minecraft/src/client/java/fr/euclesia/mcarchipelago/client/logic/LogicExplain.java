package fr.euclesia.mcarchipelago.client.logic;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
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
 * so a rule with thousands of combinations stays a handful. A dimension is expanded into the routes
 * that reach it from the origin, reached or not, so a green tile shows the items of the path it uses;
 * an advancement not yet reached is expanded the same way under its own name, so a route always ends
 * in items to find. {@link #factor} then shows that parent as one line, its name: its own tile lists
 * what it needs.
 *
 * <p>The glitch twin ({@link #glitchRoutes}) explains a yellow tile the way
 * {@link LogicEvaluation#isGlitchable} decides it: the location's glitch rule, regions through the
 * glitch entrances too, a solved price as a requirement met, and only strict-reached advancements.
 *
 * <p>Bound to one {@link LogicEvaluation} snapshot (rankings read the received counts), so its caches
 * stay valid until the next item or check, when the evaluation and this are rebuilt.
 */
public final class LogicExplain {
    /** Routes kept per node; plenty for the best route plus a couple of alternatives. */
    private static final int KEEP = 4;
    private static final String ADVANCEMENT_PREFIX = "Advancement: ";
    private static final List<Map<String, Integer>> ALWAYS = List.of(new Route());
    private static final List<Map<String, Integer>> NEVER = List.of();

    /**
     * One requirement of a route, whether the player already has it, and the headings it sits under,
     * outermost first: an advancement not yet reached ("Advancement: Bring Home the Beacon") or the
     * item it is for (a Minecraft item id from the export's labels). Empty when the location asks for
     * it directly. With {@code heading}, the line is an unreached advancement collapsed by
     * {@link #factor}: its name, and whether everything the route asks of it is met.
     */
    public record Requirement(String label, boolean have, List<String> groups, boolean heading) {
        public Requirement(String label, boolean have, List<String> groups) {
            this(label, have, groups, false);
        }
    }

    /**
     * Routes shown together, rewritten exactly: {@code common} AND (one of {@code oneOf}, when it is
     * not empty). A single route is {@code common} alone; an OR of alternatives has an empty
     * {@code common}.
     */
    public record Factored(List<Requirement> common, List<Factored> oneOf) {}

    /**
     * One line of a tile's checklist, {@code depth} indent levels in. {@code have} is null for a gray
     * connective, whose {@code text} is then a lang key ({@link #ONE_OF}, {@link #OR}); else the line
     * is a requirement, or with {@code heading} the item id heading a group or an unreached
     * advancement's name, and whether it is met.
     */
    public record Line(int depth, String text, Boolean have, boolean heading) {
        public Line(int depth, String text, Boolean have) {
            this(depth, text, have, false);
        }
    }

    public static final String ONE_OF = "gui.aem.logic.one_of";
    public static final String AND_ONE_OF = "gui.aem.logic.and_one_of";
    public static final String OR = "gui.aem.logic.or";
    public static final String ALL_OF = "gui.aem.logic.all_of";

    /**
     * Lays out a factored route set as lines. The rule: a node's requirements sit at its depth, an
     * item's requirements one level under the item; its "One of:" sits at that same depth, aligned
     * with them, and its options one level deeper; after those requirements it reads "and one of:". An option with more than one entry (requirement,
     * item group or "One of:") is headed by "All of:" at the option depth, its entries one level
     * deeper. Between options a gray "or" sits at the option depth, only when some option spans more
     * than one line. With nothing shared at the top, the alternatives sit at depth 1 with no
     * "All of:", each separated by an "or" at depth 0. A heading every requirement of a node sits
     * under is listed once, the node one level under it.
     */
    public static List<Line> layout(Factored node) {
        List<Line> out = new ArrayList<>();
        if (node.common().isEmpty() && sharedHeading(node) == null) {
            for (int i = 0; i < node.oneOf().size(); i++) {
                if (i > 0) {
                    out.add(new Line(0, OR, null));
                }
                layout(out, node.oneOf().get(i), 1);
            }
        } else {
            layout(out, node, 1);
        }
        return out;
    }

    private static void layout(List<Line> out, Factored node, int depth) {
        String shared = sharedHeading(node);
        if (shared != null) {
            out.add(new Line(depth, shared, met(node), true));
            layout(out, strip(node), depth + 1);
            return;
        }
        for (Requirement requirement : node.common()) {
            if (requirement.groups().isEmpty()) {
                out.add(new Line(depth, requirement.label(), requirement.have(), requirement.heading()));
            }
        }
        groupLines(out, node.common().stream().filter(r -> !r.groups().isEmpty()).toList(), 0, depth);
        if (node.oneOf().isEmpty()) {
            return;
        }
        out.add(new Line(depth, node.common().isEmpty() ? ONE_OF : AND_ONE_OF, null));
        boolean or = node.oneOf().stream().anyMatch(option ->
                !option.oneOf().isEmpty() || option.common().size() > 1 || !option.common().get(0).groups().isEmpty());
        for (int i = 0; i < node.oneOf().size(); i++) {
            Factored option = node.oneOf().get(i);
            if (i > 0 && or) {
                out.add(new Line(depth + 1, OR, null));
            }
            long entries = sharedHeading(option) != null ? 1
                    : option.common().stream().filter(r -> r.groups().isEmpty()).count()
                    + option.common().stream().filter(r -> !r.groups().isEmpty()).map(r -> r.groups().get(0)).distinct().count()
                    + (option.oneOf().isEmpty() ? 0 : 1);
            if (entries > 1) {
                out.add(new Line(depth + 1, ALL_OF, null));
                layout(out, option, depth + 2);
            } else {
                layout(out, option, depth + 1);
            }
        }
    }

    /**
     * Grouped requirements by their heading {@code level} levels in: the heading at {@code depth}, the
     * requirements it names directly one level under it, then its inner headings the same way.
     */
    private static void groupLines(List<Line> out, List<Requirement> members, int level, int depth) {
        Map<String, List<Requirement>> groups = new LinkedHashMap<>();
        members.forEach(r -> groups.computeIfAbsent(r.groups().get(level), key -> new ArrayList<>()).add(r));
        groups.forEach((heading, under) -> {
            out.add(new Line(depth, heading, under.stream().allMatch(Requirement::have), true));
            under.stream().filter(r -> r.groups().size() == level + 1)
                    .forEach(r -> out.add(new Line(depth + 1, r.label(), r.have(), r.heading())));
            groupLines(out, under.stream().filter(r -> r.groups().size() > level + 1).toList(), level + 1, depth + 1);
        });
    }

    /** Whether {@code node} is satisfied: all of its common requirements, and one option when it has any. */
    private static boolean met(Factored node) {
        return node.common().stream().allMatch(Requirement::have)
                && (node.oneOf().isEmpty() || node.oneOf().stream().anyMatch(LogicExplain::met));
    }

    /** Every requirement of {@code node}, its options' included. */
    private static List<Requirement> collect(Factored node, List<Requirement> out) {
        out.addAll(node.common());
        node.oneOf().forEach(option -> collect(option, out));
        return out;
    }

    /** The outermost heading every requirement of {@code node} sits under, or null. */
    private static String sharedHeading(Factored node) {
        List<Requirement> all = collect(node, new ArrayList<>());
        String first = all.isEmpty() || all.get(0).groups().isEmpty() ? null : all.get(0).groups().get(0);
        return first != null && all.stream().allMatch(r -> !r.groups().isEmpty() && r.groups().get(0).equals(first))
                ? first : null;
    }

    /** {@code node} with every requirement's outermost heading removed. */
    private static Factored strip(Factored node) {
        return new Factored(node.common().stream()
                .map(r -> new Requirement(r.label(), r.have(), r.groups().subList(1, r.groups().size()), r.heading())).toList(),
                node.oneOf().stream().map(LogicExplain::strip).toList());
    }

    /**
     * Factors the routes recursively, so what several routes share is listed once. First each route's
     * unreached advancements are collapsed to one line each ({@link #collapse}). Equality is the
     * whole requirement (same label, state and item). A route that asks for all of another one and
     * more is dropped first (absorption: the smaller one already satisfies the rule), so the result
     * expands back to exactly the remaining routes. Absorption compares requirements without their
     * state ({@link #key}): a collapsed parent's state depends on the path the route takes inside it. At each level the requirement found in the most
     * routes (ties: first seen, best route first) is pulled out: when every route has it, everything
     * they all share is listed once over what is left; otherwise the routes with it and the routes
     * without it become alternatives.
     */
    public static Factored factor(List<List<Requirement>> routes) {
        List<Set<Requirement>> kept = new ArrayList<>();
        List<Set<Requirement>> keys = new ArrayList<>();
        for (List<Requirement> route : collapse(routes)) {
            Set<Requirement> key = key(route);
            if (keys.stream().noneMatch(key::containsAll)) {
                for (int i = keys.size() - 1; i >= 0; i--) {
                    if (keys.get(i).containsAll(key)) {
                        keys.remove(i);
                        kept.remove(i);
                    }
                }
                keys.add(key);
                kept.add(new LinkedHashSet<>(route));
            }
        }
        return factorSets(kept);
    }

    /** {@code route} without the states: an item's follows from its label, a collapsed parent's from the path. */
    private static Set<Requirement> key(List<Requirement> route) {
        Set<Requirement> key = new HashSet<>();
        route.forEach(r -> key.add(new Requirement(r.label(), false, r.groups(), r.heading())));
        return key;
    }

    /**
     * Each route with every unreached advancement it leans on as one heading line, its name, met when
     * every requirement this route asks of it is (doable now); its own tile lists them. Only the
     * outermost advancement heading collapses, so item groups above it stay. Routes that then match
     * (they differed only inside an advancement) become one: the one with fewer missing.
     */
    private static List<List<Requirement>> collapse(List<List<Requirement>> routes) {
        Map<Set<Requirement>, List<Requirement>> kept = new LinkedHashMap<>();   // keyed without the states
        for (List<Requirement> route : routes) {
            List<Requirement> out = new ArrayList<>();
            Map<List<String>, Integer> parents = new HashMap<>();   // path through the advancement -> line
            for (Requirement r : route) {
                int at = 0;
                while (at < r.groups().size() && !r.groups().get(at).startsWith(ADVANCEMENT_PREFIX)) {
                    at++;
                }
                if (at == r.groups().size()) {
                    out.add(r);
                    continue;
                }
                List<String> path = r.groups().subList(0, at + 1);
                Integer line = parents.putIfAbsent(path, out.size());
                if (line == null || out.get(line).have() && !r.have()) {
                    Requirement parent = new Requirement(path.get(at).substring(ADVANCEMENT_PREFIX.length()),
                            r.have(), List.copyOf(path.subList(0, at)), true);
                    if (line == null) {
                        out.add(parent);
                    } else {
                        out.set(line, parent);
                    }
                }
            }
            Set<Requirement> key = key(out);
            List<Requirement> other = kept.get(key);
            if (other == null || missing(out) < missing(other)) {
                kept.put(key, out);
            }
        }
        return new ArrayList<>(kept.values());
    }

    private static long missing(List<Requirement> route) {
        return route.stream().filter(r -> !r.have()).count();
    }

    private static Factored factorSets(List<Set<Requirement>> routes) {
        if (routes.size() <= 1) {
            return new Factored(routes.isEmpty() ? List.of() : List.copyOf(routes.get(0)), List.of());
        }
        Map<Requirement, Integer> counts = new LinkedHashMap<>();
        routes.forEach(route -> route.forEach(r -> counts.merge(r, 1, Integer::sum)));
        Requirement top = null;
        for (Map.Entry<Requirement, Integer> entry : counts.entrySet()) {
            if (top == null || entry.getValue() > counts.get(top)) {
                top = entry.getKey();
            }
        }
        if (counts.get(top) == routes.size()) {
            // No route is the shared part alone (absorption), so every remainder is non-empty.
            List<Requirement> common = new ArrayList<>(counts.keySet());
            common.removeIf(r -> counts.get(r) < routes.size());
            List<Set<Requirement>> rest = new ArrayList<>();
            for (Set<Requirement> route : routes) {
                Set<Requirement> remainder = new LinkedHashSet<>(route);
                common.forEach(remainder::remove);
                rest.add(remainder);
            }
            Factored sub = factorSets(rest);
            common.addAll(sub.common());
            return new Factored(common, sub.oneOf());
        }
        Requirement split = top;
        List<Factored> options = new ArrayList<>();
        for (Factored part : List.of(factorSets(routes.stream().filter(r -> r.contains(split)).toList()),
                factorSets(routes.stream().filter(r -> !r.contains(split)).toList()))) {
            if (part.common().isEmpty()) {
                options.addAll(part.oneOf());   // an OR inside an OR: its alternatives join this one
            } else {
                options.add(part);
            }
        }
        return new Factored(List.of(), options);
    }

    /**
     * A route: requirement -> copies needed, plus the headings each requirement sits under. Of the
     * items, the innermost labelled subtree a requirement came from names it (Knowledge: Chest is for
     * the Crying Obsidian a Bastion chest holds, not for the Respawn Anchor made from it); every
     * advancement not yet reached on the way keeps its heading.
     */
    private static final class Route extends LinkedHashMap<String, Integer> {
        final Map<String, List<String>> groups = new HashMap<>();

        Route() {}

        Route(Map<String, Integer> from) {
            super(from);
            if (from instanceof Route route) {
                groups.putAll(route.groups);
            }
        }

        static Route of(String name, int count) {
            Route route = new Route();
            route.put(name, count);
            return route;
        }
    }

    private final LogicGraph graph;
    private final LogicEvaluation evaluation;
    /** Explains the glitch route (see the class doc); a separate instance, so separate caches. */
    private final boolean glitch;
    private LogicExplain glitchTwin;
    private final Map<Integer, List<Map<String, Integer>>> refRoutes = new HashMap<>();
    private final Map<String, List<Map<String, Integer>>> reachRoutes = new HashMap<>();
    private final Set<Integer> resolvingRefs = new HashSet<>();
    private final Set<String> resolving = new HashSet<>();
    /** Items whose recipe is being expanded: a recipe that needs itself again reads the plain price. */
    private final Set<String> expanding = new HashSet<>();
    /** Plain mode: factored prices only, no recipes (see refRoutes); its own cache and cycle guard. */
    private boolean plain;
    private final Map<Integer, List<Map<String, Integer>>> plainRoutes = new HashMap<>();
    private final Set<Integer> resolvingPlain = new HashSet<>();
    /**
     * Rule nodes walked for the current location. Recipes branch where factored prices do not, and a
     * few BACAP checks (every food, every effect) would take half a second: past the budget the rest
     * of the location is explained plain, same routes, fewer item groups.
     */
    private static final int RECIPE_BUDGET = 20_000;
    private int steps;
    /** Bumped whenever a cycle guard cut a branch: a result computed meanwhile is partial, not cached. */
    private int cycleCuts;

    LogicExplain(LogicGraph graph, LogicEvaluation evaluation) {
        this(graph, evaluation, false);
    }

    private LogicExplain(LogicGraph graph, LogicEvaluation evaluation, boolean glitch) {
        this.graph = graph;
        this.evaluation = evaluation;
        this.glitch = glitch;
    }

    /** {@link #routes(String)} by the glitch rule: the route that makes a tile yellow. */
    public List<List<Requirement>> glitchRoutes(String location) {
        if (glitchTwin == null) {
            glitchTwin = new LogicExplain(graph, evaluation, true);
        }
        return glitchTwin.routes(location);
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
        steps = 0;
        RuleNode rule = glitch ? graph.glitchRule(location) : null;
        List<Map<String, Integer>> routes;
        try {
            routes = product(regionRoutes(entry.region()), routes(rule != null ? rule : entry.rule()));
        } finally {
            plain = false;
        }
        List<List<Requirement>> out = new ArrayList<>(routes.size());
        for (Map<String, Integer> route : routes) {
            out.add(requirements(route));
        }
        return out;
    }

    private List<Requirement> requirements(Map<String, Integer> route) {
        List<Requirement> missing = new ArrayList<>();
        List<Requirement> have = new ArrayList<>();
        Map<String, List<String>> groups = route instanceof Route r ? r.groups : Map.of();
        route.forEach((name, count) -> {
            List<String> group = groups.getOrDefault(name, List.of());
            if (count == 0) {
                String label = name.startsWith(ADVANCEMENT_PREFIX) ? name.substring(ADVANCEMENT_PREFIX.length()) : name;
                have.add(new Requirement(label, true, group));   // a route only names reached advancements
                return;
            }
            int received = evaluation.count(name);
            if (received >= count) {
                have.add(new Requirement(count == 1 ? name : name + " ×" + count, true, group));
            } else {
                missing.add(new Requirement(count == 1 ? name : name + " " + received + "/" + count, false, group));
            }
        });
        missing.addAll(have);
        return missing;
    }

    // ---- flattening ----

    private List<Map<String, Integer>> routes(RuleNode node) {
        steps++;
        return switch (node) {
            case RuleNode.Const c -> c.value() ? ALWAYS : NEVER;
            case RuleNode.Has h -> List.of(Route.of(h.item(), h.count()));
            case RuleNode.Region r -> regionRoutes(r.region());
            // A glitch route leans on strict-reached advancements only (see isGlitchable). One not yet
            // reached shows its own routes under its name (a chained parent stays visible).
            case RuleNode.Loc l -> evaluation.canReachLocation(l.location()) ? List.of(Route.of(l.location(), 0))
                    : glitch ? NEVER : labelled(l.location(), locationRoutes(l.location()));
            // Glitch rules only: a solved price is met, listed by its item id (the tile shows its name).
            case RuleNode.Price p -> evaluation.canReachPrice(p.name())
                    ? List.of(Route.of(priceItem(p.name()), 0)) : NEVER;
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
            case RuleNode.Ref r -> refRoutes(r.id());
        };
    }

    /**
     * Routes into each dimension from the origin (the only free one), reached or not, solved once per
     * snapshot as a fixed point: a dimension's entrance can need an advancement inside another one (a
     * Nether start reaches the Overworld through Nether advancements, and back), so they are refined
     * together from "no route" until a pass changes nothing, the way {@link LogicEvaluation} solves
     * reachability. The glitch twin walks the glitch entrances too.
     */
    private Map<String, List<Map<String, Integer>>> regionRoutes;

    private List<Map<String, Integer>> regionRoutes(String region) {
        if (region.equals(graph.origin())) {
            return ALWAYS;
        }
        if (regionRoutes == null) {
            regionRoutes = new HashMap<>();
            // ponytail: capped passes; pruning to KEEP could in theory oscillate, 8 is far past the
            // 2-3 a four-dimension graph settles in.
            for (int pass = 0; pass < 8; pass++) {
                refRoutes.clear();       // built against the previous pass's dimension routes
                plainRoutes.clear();
                reachRoutes.clear();
                Map<String, List<Map<String, Integer>>> next = new HashMap<>();
                for (Map<String, List<LogicGraph.Edge>> edges : glitch
                        ? List.of(graph.regions(), graph.glitchRegions()) : List.of(graph.regions())) {
                    for (Map.Entry<String, List<LogicGraph.Edge>> from : edges.entrySet()) {
                        List<Map<String, Integer>> source = regionRoutes(from.getKey());
                        for (LogicGraph.Edge edge : from.getValue()) {
                            if (!edge.to().equals(graph.origin()) && !source.isEmpty()) {
                                next.computeIfAbsent(edge.to(), key -> new ArrayList<>())
                                        .addAll(product(source, routes(edge.rule())));
                            }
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
            plainRoutes.clear();
            reachRoutes.clear();
        }
        return regionRoutes.getOrDefault(region, NEVER);
    }

    private List<Map<String, Integer>> locationRoutes(String location) {
        LogicGraph.LocationEntry entry = graph.location(location);
        if (entry == null) {
            return NEVER;
        }
        return reach("loc:" + location, () -> product(regionRoutes(entry.region()), routes(entry.rule())));
    }

    /** A price's item id ("iron_ingot (stack)" -> "minecraft:iron_ingot"), the way labels name groups. */
    private static String priceItem(String price) {
        String item = price.endsWith(" (stack)") ? price.substring(0, price.length() - " (stack)".length()) : price;
        return item.contains(":") ? item : "minecraft:" + item;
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

    /**
     * A ref's routes. A labelled price is explained through its recipe, the same logic before
     * factoring, so what its ingredients need stays under their own names (Crying Obsidian's Bastion
     * chest inside the Respawn Anchor). A recipe that comes back round to an item already being
     * expanded (iron ingot from iron block from iron ingot) reads that item's factored price in
     * <em>plain</em> mode instead: equivalent logic, its own cache and cycle guard, and no recipes, so
     * the loop ends there instead of cutting a route.
     */
    // ponytail: a ref reached during another item's expansion is cached with that context's grouping;
    // the routes are the same either way, only which item a requirement is listed under can differ.
    private List<Map<String, Integer>> refRoutes(int id) {
        if (steps > RECIPE_BUDGET) {
            plain = true;   // for the rest of this location (routes(String) resets it)
        }
        Map<Integer, List<Map<String, Integer>>> cache = plain ? plainRoutes : refRoutes;
        if (cache.containsKey(id)) {
            return cache.get(id);
        }
        RuleNode definition = graph.definition(id);
        if (definition == null) {
            return NEVER;
        }
        String label = graph.label(id);
        String item = label == null ? null
                : label.endsWith(" (stack)") ? label.substring(0, label.length() - " (stack)".length()) : label;
        String group = item == null ? null : item.contains(":") ? item : "minecraft:" + item;
        RuleNode recipe = plain || label == null ? null : graph.recipe(label);
        if (recipe != null && expanding.contains(item)) {
            boolean outer = plain;
            plain = true;
            try {
                return labelled(group, refRoutes(id));
            } finally {
                plain = outer;
            }
        }
        Set<Integer> guard = plain ? resolvingPlain : resolvingRefs;
        if (!guard.add(id)) {
            cycleCuts++;
            return NEVER;
        }
        if (recipe != null) {
            expanding.add(item);
        }
        try {
            int cuts = cycleCuts;
            List<Map<String, Integer>> result = labelled(group, routes(recipe != null ? recipe : definition));
            if (cuts == cycleCuts) {
                cache.put(id, result);
            }
            return result;
        } finally {
            guard.remove(id);
            if (recipe != null) {
                expanding.remove(item);
            }
        }
    }

    // ---- route algebra ----

    /**
     * {@code routes} under the heading {@code group}: an advancement heads every requirement, an item
     * only those not yet named for an item (see {@link Route}).
     */
    private static List<Map<String, Integer>> labelled(String group, List<Map<String, Integer>> routes) {
        if (group == null || routes.isEmpty() || routes == ALWAYS) {
            return routes;
        }
        boolean advancement = group.startsWith(ADVANCEMENT_PREFIX);
        List<Map<String, Integer>> out = new ArrayList<>(routes.size());
        for (Map<String, Integer> route : routes) {
            Route copy = new Route(route);
            copy.keySet().forEach(name -> {
                List<String> path = copy.groups.getOrDefault(name, List.of());
                if (advancement || path.stream().allMatch(g -> g.startsWith(ADVANCEMENT_PREFIX))) {
                    List<String> headed = new ArrayList<>(path.size() + 1);
                    headed.add(group);
                    headed.addAll(path);
                    copy.groups.put(name, List.copyOf(headed));
                }
            });
            out.add(copy);
        }
        return out;
    }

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
                Route merged = new Route(left);
                right.forEach((name, count) -> merged.merge(name, count, Math::max));
                if (right instanceof Route r) {
                    r.groups.forEach(merged.groups::putIfAbsent);
                }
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
