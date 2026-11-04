"""Serializes the world's logic graph for the Fabric mod.

The mod can't run the apworld, so we ship the region graph + per-location reachability
rules (as serialized AST nodes, see ``rules/ast.py``) in ``slot_data``. The mod's Java
evaluator interprets this against the items the slot has received to decide, per
advancement, whether it is reachable now (in logic), not yet (out of logic), or checked.

Shape::

    {
      "origin": "Menu",
      "regions": { "<region>": [ {"to": "<region>", "rule": <ast>}, ... ] },
      "locations": {
         "<AP location name>": {"game_id": "<mc id>", "region": "<region>", "rule": <ast>}
      },
      "glitch": { "<AP location name>": {"rule": <ast>} },
      "prices": { "<price name>": {"rule": <ast>} },
      "recipes": { "<price name>": {"rule": <ast>} },
      "definitions": { "<id>": <ast>, ... },
      "labels": { "<id>": "<price name>" }
    }

``glitch`` holds the permissive rule for the locations whose two graphs disagree (see
:func:`_glitch_rules`); the mod falls back to it when the strict rule says unreachable, to colour a
tile GLITCHABLE instead of out-of-logic. Absent locations have identical rules in both graphs, and
the whole map is empty when the glitch_logic option is off.

``prices`` holds the item prices that glitch rules name with ``{"k": "price", "p": <name>}``
(ast.PriceRef). A price can name another, cycles included, so a price node means the least fixed
point of this table, solved against the strict snapshot like the glitch rules themselves.

``labels`` and ``recipes`` only explain, nothing evaluates them: ``labels`` names the definitions
that price an item ("crying_obsidian", "glowstone (stack)"), and ``recipes`` holds that item's
price before factoring, built from its ingredients' prices, so the mod can say what each
requirement of a route is for (see :func:`_price_labels`).

All keys/strings are plain (region names are normalised away from enum members in
``create_regions``). Rules contain only the primitive node kinds documented in
``logic/ast.py`` — plus ``{"k": "ref", "id": <int>}``, a pointer into ``definitions``. Refs are a
pure serialization shrink (see :func:`_dedup_rules`): a shared subtree is emitted once in
``definitions`` and referenced everywhere it occurs, so a BACAP slot_data stays small instead of
re-inlining the same acquisition subtrees thousands of times. The mod resolves a ref by evaluating
its definition (``RuleNode.Ref`` / ``LogicGraph``); the apworld's own reachability never sees refs
(it evaluates the live AST), so generation is unaffected.
"""
from __future__ import annotations

from collections import Counter

from .data import MCLocationCategory
from .logic.ast import ReachLocation, at_least
from .regions import MCRegion

# game_id of the Archipelago advancement-tab root tile (mirrors APTrackerRegistry.TAB_ROOT_ID).
AP_TAB_ROOT_GAME_ID = "aem:archipelago"


def _region_name(region) -> str:
    """Plain region name for the export. An MCRegion is a (str, Enum) member whose str() is
    "MCRegion.OVERWORLD"; `region + ""` returns the raw underlying value ("Overworld") instead, so
    the shipped location regions match the origin / region-graph edges (which use MCRegion.value).
    Mirrors ast.ReachRegion's normalisation."""
    return region + "" if isinstance(region, str) else str(region)


def build_logic_export(world) -> dict:
    # Locations created this seed, keyed name -> MCLocationData. Uses the world's own active set
    # (not the vanilla-only ALL_LOCATIONS) so optional packs like BACAP — whose advancements also
    # appear in logic_rules — resolve here instead of raising KeyError.
    loc_lookup = world._get_active_locations()

    # Actual region each location was placed in (create_regions derives it from the rule, so it is not
    # the data-declared default) — the mod gates region reachability on this. Normalise to the plain
    # region value: parent_region.name is an MCRegion (str, Enum) member, and AP's slot_data encoder
    # (NetUtils.convert_to_base_types) stringifies it via Enum.__str__ to "MCRegion.OVERWORLD" — which
    # would never match the ".value" names ("Overworld") the origin and region-graph edges ship with,
    # so the mod could not reach any location's region and every tile rendered out-of-logic (red).
    # (`region + ""` yields the raw str buffer, like ast.ReachRegion; plain json.dumps hides the bug.)
    placed_region = {loc.name: _region_name(loc.parent_region.name)
                     for loc in world.multiworld.get_locations(world.player)}

    # Per-location rules captured during set_rules (only locations created this seed).
    locations: dict[str, dict] = {}
    for name, rule in getattr(world, "logic_rules", {}).items():
        loc_data = loc_lookup[name]
        locations[name] = {
            "game_id": loc_data.game_id,
            "region": placed_region.get(name, _region_name(loc_data.region)),
            "rule": rule.to_dict(),
        }

    # Region graph captured during create_regions.
    regions: dict[str, list] = {}
    for from_region, entrances in getattr(world, "logic_region_rules", {}).items():
        regions[from_region] = [
            {"to": entrance["to"], "rule": entrance["rule"].to_dict()}
            for entrance in entrances
        ]

    origin = MCRegion.MENU.value

    # Synthetic entry for the Archipelago tab root tile: it's a datapack advancement, not an AP
    # location, so without this it would never be coloured. Its rule mirrors the goal's advancement
    # gate — "at least `advancements_required` advancement locations reachable" — so the root tile
    # turns in-logic exactly when enough advancements become completable. Region is the always-reachable
    # origin, leaving the count rule as the only gate. (Bosses are tracked by their own kill tiles.)
    advancement_names = [
        name for name in locations
        if loc_lookup[name].category == MCLocationCategory.ADVANCEMENT
    ]
    required = min(world.options.advancements_required.value, len(advancement_names))
    root_rule = at_least(required, [ReachLocation(world.player, name) for name in advancement_names])
    locations[f"__{AP_TAB_ROOT_GAME_ID}__"] = {
        "game_id": AP_TAB_ROOT_GAME_ID,
        "region": origin,
        "rule": root_rule.to_dict(),
    }

    export = {
        "origin": origin,
        "regions": regions,
        "locations": locations,
    }
    export["glitch"], export["prices"] = _glitch_rules(world, locations)
    if world.options.glitch_logic:
        # Entrances only a glitch route opens (a cast Nether portal): the mod's yellow walks these on
        # top of "regions" when it asks whether a location's region is reachable.
        export["glitch_regions"] = {
            from_region: [{"to": entrance["to"], "rule": entrance["rule"].to_dict()} for entrance in entrances]
            for from_region, entrances in getattr(world, "logic_glitch_region_rules", {}).items()
        }
    labels = _price_labels(world)
    # The unfactored rule of each labelled price: the mod explains through it so a requirement lands
    # under the ingredient it is for (Crying Obsidian inside a Respawn Anchor), not just the outer item.
    recipes = getattr(world, "_strict_recipes", {})
    export["recipes"] = {name: {"rule": recipes[name].to_dict()}
                         for name in sorted(set(labels.values()))
                         if recipes.get(name) is not None and recipes[name] is not world._strict_prices.get(name)}
    _dedup_rules(export, labels)
    return export


def _price_labels(world) -> dict:
    """Serialized price subtree (by dict identity) -> the item it prices, for ``export["labels"]``.

    ``to_dict`` is memoized per interned node, so a rule that reads an item's price holds that very
    dict. Only composites are labelled (a leaf price is its own explanation), and a subtree that
    prices two different items (dyes of one recipe shape) is left unlabelled rather than named for
    one of them. Metadata only: the mod groups requirements under these names, nothing evaluates them."""
    labels: dict[int, str] = {}
    ambiguous: set[int] = set()
    for name, price in getattr(world, "_strict_prices", {}).items():   # fixed_point.price_name keys
        if price is None or not getattr(price, "children", None):
            continue
        base = name.removesuffix(" (stack)")
        node_id = id(price.to_dict())
        # The price name ("glowstone (stack)" for a stack), so the mod can find its recipe; one item's
        # one-item and stack prices often share a node, which is not ambiguous.
        held = labels.setdefault(node_id, name)
        if held.removesuffix(" (stack)") != base:
            ambiguous.add(node_id)
    for node_id in ambiguous:
        del labels[node_id]
    return labels


def _glitch_rules(world, locations: dict) -> tuple[dict, dict]:
    """The permissive twin of each location rule, ``{name: {"rule": <ast>}}`` — but ONLY where it
    differs from the strict one.

    Strict logic drops routes the player can't count on (RuleHelper._demote), which is right for item
    placement and wrong for a tracker: a check you could do this minute with a bit of luck would sit
    there red. The mod evaluates this second rule for anything strict logic calls unreachable, and
    paints it GLITCHABLE (yellow) when it passes.

    Most locations DO differ — measured 94/104 at defaults and 927/1182 on a BACAP seed with every
    lock on, because structure_located hands nearly anything findable a free ``Const(True)``. So the
    "only the differences" filter earns less than it looks like; what keeps this affordable is
    _dedup_rules hoisting the shared subtrees into the same ``definitions`` table, leaving a glitch
    rule as a handful of refs, plus ast._Interned handing the second pass the very same node objects
    (caches already warm) rather than rebuilding them.

    Empty when the player turned glitch_logic off, which is the whole of that option: it changes what
    the tracker tells you and nothing else. Placement never consults this graph.

    Only LOCATION rules get a twin, and today that costs nothing: every region edge built in
    create_regions is has/reached/knowledge — leaves that read the same in both graphs — except
    can_get_obsidian(), which serializes identically strict and glitch under either start dimension.
    An edge built from a demotable helper would be the case to revisit.
    """
    if not world.options.glitch_logic:
        return {}, {}
    from .logic.root import build_location_rules  # local import: module-level would cycle

    glitch: dict[str, dict] = {}
    for name, rule in build_location_rules(world, glitch=True).items():
        if name not in locations:
            continue  # a location this seed didn't create
        as_dict = rule.to_dict()
        if as_dict != locations[name]["rule"]:
            glitch[name] = {"rule": as_dict}
    return glitch, _referenced_prices(glitch, world._glitch_prices)


def _referenced_prices(glitch: dict, table: dict) -> dict:
    """``{name: {"rule": <ast>}}`` for every price a glitch rule names, directly or through another
    price. A price with no route (None) ships as false."""
    prices: dict[str, dict] = {}
    seen: set[int] = set()
    todo = [holder["rule"] for holder in glitch.values()]
    while todo:
        node = todo.pop()
        if id(node) in seen:
            continue   # to_dict is memoized: a shared subtree is one dict, walked once
        seen.add(id(node))
        if node["k"] == "price":
            name = node["p"]
            if name not in prices:
                price = table[name]
                prices[name] = {"rule": price.to_dict() if price is not None else {"k": "const", "v": False}}
                todo.append(prices[name]["rule"])
        else:
            todo.extend(node.get("c", ()))
    return prices


def _dedup_rules(export: dict, labels: dict | None = None) -> None:
    """Common-subexpression elimination over the exported rule forest, in place.

    Every composite subtree that occurs more than once (within one rule or across rules) is hoisted
    into ``export["definitions"]`` once and replaced by a ``{"k": "ref", "id": N}`` node. The bloat
    in a BACAP export is the SAME acquisition subtrees (planks, dyes, an entity-unlock-bearing tree)
    re-inlined thousands of times; sharing them collapses a multi-megabyte export to a small one
    with identical logic. Leaves (``has``/``region``/``loc``/``const``) are left inline — they are
    smaller than a ref, so hoisting them would only bloat the table.

    ``labels`` (dict identity -> item, see _price_labels) are hoisted too, even when used once, and
    their ids land in ``export["labels"]`` so the mod can name what a subtree is for."""
    labels = labels or {}
    holders = list(export["locations"].values())
    holders.extend(export.get("glitch", {}).values())
    holders.extend(export.get("prices", {}).values())
    holders.extend(export.get("recipes", {}).values())
    for edges in [*export["regions"].values(), *export.get("glitch_regions", {}).values()]:
        holders.extend(edges)

    # Canonical key of a subtree (commutative children sorted so reordered ANDs/ORs still share).
    # ("n", …) marks a composite (hoistable), ("l", …) a leaf; ``composites`` records which ids are which.
    occurrences: Counter = Counter()

    # Memoized on the dict's identity, not its contents: to_dict() is itself memoized, so a
    # subtree shared by a thousand rules is ONE dict object reached a thousand times. Without this
    # the walk re-descends each of those thousand paths — the serialized forest is a DAG, and
    # treating it as a tree is what made a glitch-graph export unaffordable (each visit also
    # rebuilds the nested key tuples). Counting still sees every occurrence: a memo hit adds the
    # cached key's count without re-walking below it.
    memo: dict[int, int] = {}

    # Keys are interned to ints, so a composite's key is a flat tuple of its children's ints. As
    # nested tuples, every Counter bump, sort and set lookup re-hashed or deep-compared the whole
    # subtree (CPython never caches a tuple's hash) — a BACAP glitch export spent 10+ minutes here.
    # Only equality between keys matters (ref ids follow traversal order), which interning keeps.
    key_ids: dict[tuple, int] = {}
    composites: set[int] = set()

    def intern(shape: tuple) -> int:
        return key_ids.setdefault(shape, len(key_ids))

    key_labels: dict[int, str | None] = {}   # None: two items share the subtree, so no name

    def key_of(node: dict):
        cached = memo.get(id(node))
        if cached is not None:
            occurrences[cached] += 1
            return cached
        children = node.get("c")
        if children is None:
            key = intern(("l", node["k"], node.get("i"), node.get("n"), node.get("r"),
                          node.get("l"), node.get("v"), node.get("p")))
        else:
            child_keys = tuple(key_of(child) for child in children)
            if node["k"] in ("and", "or", "atleast"):
                child_keys = tuple(sorted(child_keys))
            key = intern(("n", node["k"], node.get("n"), child_keys))
            composites.add(key)
        label = labels.get(id(node))
        if label is not None and key in composites:
            held = key_labels.get(key, label)
            same = held is not None and held.removesuffix(" (stack)") == label.removesuffix(" (stack)")
            key_labels[key] = held if same else None
        memo[id(node)] = key
        occurrences[key] += 1
        return key

    for holder in holders:
        key_of(holder["rule"])

    named = {key: label for key, label in key_labels.items() if label is not None}
    shareable = {key for key, count in occurrences.items() if count >= 2 and key in composites}
    shareable |= named.keys()
    if not shareable:
        export["definitions"] = {}
        return

    ref_ids: dict = {}
    definitions: dict = {}
    ref_labels: dict[str, str] = {}

    rewritten_memo: dict[int, tuple] = {}

    def rewrite(node: dict):
        """Return ``(rewritten_node, original_canonical_key)`` — the key stays the pre-rewrite one
        so a parent's key matches the counting pass even when a child became a ref. Memoized on
        identity for the same reason ``key_of`` is: one shared subtree, one rewrite."""
        cached = rewritten_memo.get(id(node))
        if cached is not None:
            return cached
        children = node.get("c")
        if children is None:
            key = intern(("l", node["k"], node.get("i"), node.get("n"), node.get("r"),
                          node.get("l"), node.get("v"), node.get("p")))
            new_node = node
        else:
            rewritten = [rewrite(child) for child in children]
            child_keys = tuple(child_key for _, child_key in rewritten)
            if node["k"] in ("and", "or", "atleast"):
                child_keys = tuple(sorted(child_keys))
            key = intern(("n", node["k"], node.get("n"), child_keys))
            composites.add(key)
            new_node = {**node, "c": [child for child, _ in rewritten]}
        if key in shareable:
            ref_id = ref_ids.get(key)
            if ref_id is None:
                ref_id = ref_ids[key] = len(ref_ids)
                definitions[ref_id] = new_node  # children already refs → nested sharing
                if key in named:
                    ref_labels[str(ref_id)] = named[key]
            result = ({"k": "ref", "id": ref_id}, key)
        else:
            result = (new_node, key)
        rewritten_memo[id(node)] = result
        return result

    for holder in holders:
        holder["rule"] = rewrite(holder["rule"])[0]

    export["definitions"] = {str(ref_id): node for ref_id, node in definitions.items()}
    if ref_labels:
        export["labels"] = ref_labels
