package fr.euclesia.mcarchipelago.client.logic;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * One reachability pass over a {@link LogicGraph} for a fixed snapshot of received items.
 *
 * <p>Region and location reachability is the <em>least fixed point</em> of the logic graph.
 * The rules are monotone ({@code const}/{@code has}/{@code region}/{@code loc}/{@code and}/
 * {@code or} — no negation), so we start with everything unreachable (only the origin region
 * reachable) and re-evaluate every edge and location until a full pass flips nothing new to
 * reachable. This mirrors {@code ExportEvaluator} in {@code tools/logic_selfcheck.py}, which is
 * validated against Archipelago's own {@code CollectionState} (its monotonic region sweep).
 *
 * <p>A naive memoised DFS with a cycle guard ({@code cache.put(region, false)} while a region is
 * in progress) is <strong>not</strong> correct here: it caches the temporary {@code false} into
 * sibling locations evaluated mid-cycle, producing order-dependent false negatives. Concretely,
 * the Nether entrance depends on reaching "Ice Bucket Challenge", whose rule ORs several
 * Nether-region locations before an always-true Overworld branch — so those locations get cached
 * unreachable while the Nether is still resolving, and never recover. The fixed point below
 * resolves the cycle the same way Archipelago does.
 *
 * <p>Inputs are the RECEIVED items (counts) and the locations already CHECKED, which seed the pass as
 * facts (see {@link #solve}). A new pass must be created whenever either changes — see
 * {@link DataLogicProvider}, which watches both versions. With nothing checked yet the result is
 * identical to a rules-only sweep, which is what keeps parity with {@code tools/logic_selfcheck.py}
 * and Archipelago's own {@code CollectionState}.
 */
public final class LogicEvaluation {
    /** Supplies the number of copies of an item the slot has received. */
    @FunctionalInterface
    public interface ItemAvailability {
        int count(String itemName);
    }

    /** Whether the slot has already checked an AP location, by location name. */
    @FunctionalInterface
    public interface CheckedLocations {
        boolean isChecked(String locationName);
    }

    private final LogicGraph graph;
    private final ItemAvailability items;
    private final CheckedLocations checked;
    private final Map<String, Boolean> regionReach = new HashMap<>();
    /**
     * Glitch evaluation (isGlitchable) reads regions through the glitch entrances too, a cast Nether
     * portal, and its refs see that snapshot, so they keep their own cache. Filled lazily, like prices.
     */
    private boolean glitchMode;
    private Set<String> glitchRegionReach;
    private final Map<Integer, Boolean> glitchRefCache = new HashMap<>();
    private final Map<String, Boolean> locationReach = new HashMap<>();
    /** Glitch item prices solved reachable; filled by {@link #solvePrices} on the first glitch query. */
    private final Set<String> priceReach = new HashSet<>();
    private boolean pricesSolved;
    private final Set<Integer> resolvingRefs = new HashSet<>();
    /** Ref results for the CURRENT reach snapshot; cleared whenever {@link #solve} flips anything. */
    private final Map<Integer, Boolean> refCache = new HashMap<>();

    LogicEvaluation(LogicGraph graph, ItemAvailability items, CheckedLocations checked) {
        this.checked = checked;
        this.graph = graph;
        this.items = items;
        solve();
    }

    public boolean has(String item, int count) {
        return items.count(item) >= count;
    }

    /** Copies of {@code item} received. */
    int count(String item) {
        return items.count(item);
    }

    private LogicExplain explain;

    /** The route explainer for this snapshot, built on first use. */
    LogicExplain explain() {
        if (explain == null) {
            explain = new LogicExplain(graph, this);
        }
        return explain;
    }

    /** Reads the solved snapshot; {@link RuleNode.Region} calls this during {@link #solve}. */
    public boolean canReachRegion(String region) {
        if (glitchMode) {
            return glitchRegionReach.contains(region);
        }
        return Boolean.TRUE.equals(regionReach.get(region));
    }

    /** Reads the solved snapshot; {@link RuleNode.Loc} calls this during {@link #solve}. */
    public boolean canReachLocation(String name) {
        return Boolean.TRUE.equals(locationReach.get(name));
    }

    /** Reads the solved price snapshot; {@link RuleNode.Price} calls this. */
    public boolean canReachPrice(String name) {
        return priceReach.contains(name);
    }

    /**
     * Whether {@code name} is reachable by a route the randomizer refused to count on — a rare drop,
     * a chest in a structure the seed doesn't treat as progression, a Wandering Trader (see
     * {@code RuleHelper._demote} in the apworld). False when the seed shipped no permissive rule for
     * this location, which is the usual case: the two graphs agree almost everywhere.
     *
     * <p>Evaluated against the SOLVED strict snapshot rather than a second fixed point of its own.
     * That is the definition of yellow, not a shortcut: yellow means doable RIGHT NOW if the game
     * cooperates, so exactly one unreliable step is allowed. A glitch route may lean on any location
     * strict logic already grants — those you can simply go and do — but never on another glitch
     * route, because a check that needs an unreliable one done first is not doable right now. It goes
     * red, and re-colours by itself the moment you actually pull the first one off: the check lands in
     * the checked set and {@link #solve} seeds it as fact. Sequence is handled by time, not prediction.
     */
    public boolean isGlitchable(String name) {
        LogicGraph.LocationEntry entry = graph.location(name);
        if (entry == null) {
            return false;
        }
        RuleNode rule = graph.glitchRule(name);
        if (rule == null && canReachRegion(entry.region())) {
            return false;   // the two graphs agree here, and strict logic already said no
        }
        glitchMode = true;
        try {
            if (glitchRegionReach == null) {
                solveGlitchRegions();
            }
            if (!pricesSolved) {
                solvePrices();
            }
            // Same two conditions solve() uses for a location, region included. Testing the rule alone
            // would paint a Nether advancement yellow while the player has no way into the Nether at
            // all, since a rule need not repeat the region its location already sits in.
            if (!canReachRegion(entry.region())) {
                return false;
            }
            // No glitch rule means it equals the strict one, which only a glitch-only region can now
            // satisfy (a Nether advancement behind a cast portal).
            return (rule != null ? rule : entry.rule()).eval(this);
        } finally {
            glitchMode = false;
        }
    }

    /**
     * Regions reachable once glitch entrances count too: the strict snapshot, then a fixed point over
     * the strict and glitch edges, evaluated in glitch mode. Mirrors _solve_glitch_regions in
     * tools/logic_selfcheck.py.
     */
    private void solveGlitchRegions() {
        glitchRegionReach = new HashSet<>();
        regionReach.forEach((region, reached) -> {
            if (reached) {
                glitchRegionReach.add(region);
            }
        });
        boolean changed = true;
        while (changed) { // monotone, so this terminates
            changed = false;
            for (Map<String, List<LogicGraph.Edge>> edges : List.of(graph.regions(), graph.glitchRegions())) {
                for (Map.Entry<String, List<LogicGraph.Edge>> entry : edges.entrySet()) {
                    for (LogicGraph.Edge edge : entry.getValue()) {
                        if (!glitchRegionReach.contains(edge.to())
                                && glitchRegionReach.contains(entry.getKey())
                                && edge.rule().eval(this)) {
                            glitchRegionReach.add(edge.to());
                            glitchRefCache.clear();
                            changed = true;
                        }
                    }
                }
            }
        }
    }

    /**
     * Evaluate a shared subtree behind a {@code ref}. Definitions are acyclic by construction
     * (the exporter only hoists subtrees of the acyclic rule forest), so the guard below is purely
     * defensive: a re-entered id means a cycle slipped through, which resolves to {@code false}
     * (unreachable) rather than recursing forever.
     *
     * <p>Results ARE cached, but only for the current reach snapshot: a ref reads nothing except the
     * fixed item counts and the region/location maps, so its value holds until {@link #solve} flips
     * one of those, which clears the cache. Without this, refs sharing refs re-expand the DAG as a
     * tree — exponential, and enough to freeze the advancement screen on a glitch-logic seed.
     */
    boolean evalRef(int id) {
        RuleNode definition = graph.definition(id);
        if (definition == null) {
            return false;
        }
        Map<Integer, Boolean> cache = glitchMode ? glitchRefCache : refCache;
        Boolean cached = cache.get(id);
        if (cached != null) {
            return cached;
        }
        if (!resolvingRefs.add(id)) {
            return false;
        }
        try {
            boolean result = definition.eval(this);
            cache.put(id, result);
            return result;
        } finally {
            resolvingRefs.remove(id);
        }
    }

    /**
     * The least fixed point of the glitch price table over the solved strict snapshot. Prices name
     * each other in cycles (iron ingot from iron block from iron ingot), so like regions and locations
     * they start unreachable and flip until a pass changes nothing. Strict rules never contain a price,
     * so this runs once, lazily, after {@link #solve}.
     */
    private void solvePrices() {
        pricesSolved = true;
        boolean changed = true;
        while (changed) { // monotone ⇒ terminates
            changed = false;
            for (Map.Entry<String, RuleNode> entry : graph.prices().entrySet()) {
                if (!priceReach.contains(entry.getKey()) && entry.getValue().eval(this)) {
                    priceReach.add(entry.getKey());
                    refCache.clear();
                    glitchRefCache.clear();
                    changed = true;
                }
            }
        }
    }

    private void solve() {
        regionReach.put(graph.origin(), true);
        // A checked location is history, not a prediction: you completed it, so whatever it gates is
        // open regardless of whether the rules can explain how. Seeding those in before the fixed
        // point lets reality propagate — complete Ice Bucket Challenge by a route logic never modelled
        // and the Nether edge (which asks for loc("Ice Bucket Challenge")) resolves the moment the
        // Dimension Unlock arrives, instead of the whole dimension reading unreachable forever.
        for (String name : graph.locations().keySet()) {
            if (checked.isChecked(name)) {
                locationReach.put(name, true);
            }
        }
        boolean changed = true;
        while (changed) { // monotone ⇒ terminates (a pass can only flip false → true)
            changed = false;
            for (Map.Entry<String, List<LogicGraph.Edge>> entry : graph.regions().entrySet()) {
                String from = entry.getKey();
                for (LogicGraph.Edge edge : entry.getValue()) {
                    if (!canReachRegion(edge.to())
                            && canReachRegion(from)
                            && edge.rule().eval(this)) {
                        regionReach.put(edge.to(), true);
                        refCache.clear();
                        changed = true;
                    }
                }
            }
            for (Map.Entry<String, LogicGraph.LocationEntry> entry : graph.locations().entrySet()) {
                LogicGraph.LocationEntry loc = entry.getValue();
                if (!canReachLocation(entry.getKey())
                        && canReachRegion(loc.region())
                        && loc.rule().eval(this)) {
                    locationReach.put(entry.getKey(), true);
                    refCache.clear();
                    changed = true;
                }
            }
        }
    }
}
