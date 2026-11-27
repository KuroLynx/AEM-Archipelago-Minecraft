"""Content registry: parses a *content pack* into typed records with stable Archipelago IDs.

A pack is a directory under ``minecraft_aem/packs/<name>/`` holding ``entities.json`` and
``structures.json`` plus a ``manifest.json`` (and ``meta.json``), describing one content source —
vanilla today, mods / datapacks / other MC versions later. ``entities.json`` (the mob registry) and
``structures.json`` are dumped from the running game (``/aem dump entities`` / ``structures``);
advancement *locations* come from the manifest (the data-driven source the trigger compiler also
reads), so vanilla, mods and datapacks are handled uniformly. (Item AP classifications/counts are the
one apworld-design table that is not a pack file — ``minecraft/content/items.csv``, plus its Knowledge
sibling ``knowledges.csv``.)

``load_pack(name)`` returns a :class:`ContentRegistry` bundling the parsed records; ``data.py``
re-exports them as the module-level globals the rest of the apworld already imports.
"""
import json
from dataclasses import dataclass
from importlib.resources import files

from BaseClasses import ItemClassification

# Location-name prefixes live with the other rule constants; the loaders build AP location names
# from them. logic.constants is import-cycle-safe (it imports nothing from this package).
from ..logic.constants import (
    ADVANCEMENT_PREFIX,
    BOSS_KILL_PREFIX,
    ENTITY_KILL_PREFIX,
    KNOWLEDGE_PREFIX,
)

# Base IDs (unchanged from data.py — moving them here keeps every AP id identical).
BASE_ID_ITEMS           = 0xEC0000
BASE_ID_ENTITY_UNLOCK   = 0xEC0100
BASE_ID_STRUCT_UNLOCK   = 0xEC0200
# A structure group's own unlock item (split_structure_variants off), for a group with no structure of its
# name: + the lowest member's structure id, so it is stable and no two groups share one.
BASE_ID_STRUCT_GROUP    = 0xEC0300
BASE_ID_LOC_ADVANCEMENT = 0xEC1000
BASE_ID_LOC_BOSS_KILL   = 0xEC1100
BASE_ID_LOC_MOB_KILL    = 0xEC1200
BASE_ID_LOC_STRUCTURE   = 0xEC1300
# Vanilla advancements BACAP rewrites under another title: their BACAP-titled twin locations.
BASE_ID_LOC_BACAP_RENAMED = 0xEC1400
BASE_ID_LOC_BACAP       = 0xEC2000  # datapack advancement locations (manifest-only packs)
# Knowledge items live in their own block (knowledges.csv), not in items.csv's: there is one row per
# gate and the station/container rows are appended as packs are dumped, so a shared block would shift
# every later item's id each time one is added. 0xEC3000 is filler.py's.
BASE_ID_KNOWLEDGE       = 0xEC4000


class MCLocationCategory:
    ADVANCEMENT = "advancement"
    MOB_KILL    = "mob_kill"
    BOSS_KILL   = "boss_kill"


class MCEntityCategory:
    PASSIVE = "passive"
    NEUTRAL = "neutral"
    HOSTILE = "hostile"
    BOSS    = "boss"


class MCKnowledgeCategory:
    """What a Knowledge gates, and the preset the ``knowledge_gates`` option groups it under.

    TOOL/ARMOR/MISC gate an *item* (its craft/pickup, via ``TOOL_LOCKS``): a sword needs Sword
    Handling, an elytra needs Flying. STATION/CONTAINER gate a *block* — both its craft/pickup and its
    use, so a locked furnace can neither be made nor opened, including ones found in a village.
    """
    TOOL      = "tool"
    ARMOR     = "armor"
    MISC      = "misc"
    STATION   = "station"
    CONTAINER = "container"


@dataclass
class MCItemData:
    id: int
    classification: ItemClassification
    count: int


@dataclass
class MCKnowledgeData:
    """One row of ``knowledges.csv``: a gate the player can switch on or off per seed.

    ``name`` is the bare knowledge ("Sword Handling"); the AP item is ``KNOWLEDGE_PREFIX + name``.
    ``category`` is an :class:`MCKnowledgeCategory` value, which is both what the knowledge gates and
    the preset ``knowledge_gates`` groups it under.
    """
    id: int
    name: str
    category: str
    classification: ItemClassification
    count: int

    @property
    def item_name(self) -> str:
        return f"{KNOWLEDGE_PREFIX}{self.name}"


@dataclass
class MCLocationData:
    id: int
    category: str
    region: str = "Overworld"
    game_id: str = ""
    challenge: bool = False
    # The pack tab this advancement lives on ("nether", "challenges", …). Empty for non-advancement
    # locations. Lets an option address a whole tab — challenge_sanity uses it to keep BACAP's
    # "Super Challenges" tab out while still taking the challenge frames scattered elsewhere.
    tab: str = ""


@dataclass
class MCMobData:
    id: int
    category: str
    region: str
    breedable: bool
    tameable: bool
    leashable: bool
    game_id: str
    # The biomes whose spawner list names this mob, bare and sorted (EntitiesDump's `biomes`). Empty
    # means "no natural biome spawn at all" — a creaking hatched from a heart, a sniffer from an egg,
    # a boss summoned — which is NOT the same claim as "spawns anywhere". Absent in a pack dumped
    # before the field existed, which reads the same as empty; see data.BIOME_BOUND_MOBS.
    biomes: tuple[str, ...] = ()
    # A dispenser can put a head item on it (EntitiesDump's `can_wear_head`): who can be the subject
    # of an equipment.head predicate. Absent in a pack dumped before the field existed, which reads
    # as True: no restriction, the behaviour before the field.
    can_wear_head: bool = True
    # No unlock_classification: an Entity Unlock is always a logic gate, and whether it rises from
    # progression_skip_balancing to full progression depends on the seed (does it gate a goal boss?),
    # so it is computed at item creation — see MCWorld._mob_classification — exactly like structures.


@dataclass
class MCStructureData:
    id: int
    region: str
    game_id: str             # the mod-facing registry id ("minecraft:ancient_city"), for slot_data
    label: str = ""          # display name = prettify(game_id); cosmetic — YAML option + AP item label
    blocks: tuple = ()  # palette block ids (natural generation); see logic.acquisition
    # (block, chance) for the palette blocks not in every one generated (structures.json
    # block_chances, read off a jigsaw structure's pools); the rest are always there.
    block_chances: tuple = ()
    # classification is NOT stored: a Structure Unlock is always a logic gate, and whether it rises
    # from progression_skip_balancing to progression depends on the seed (does it gate a goal boss?),
    # so it is computed at item creation — see MCWorld.create_item.


_CLASS_MAP = {
    "progression": ItemClassification.progression,
    "progression_skip_balancing": ItemClassification.progression_skip_balancing,
    "useful": ItemClassification.useful,
    "filler": ItemClassification.filler,
    "trap": ItemClassification.trap,
}

# The minecraft package root (e.g. "worlds.minecraft_aem"); pack dirs live under it in packs/<name>.
_MC_ROOT = __package__.rsplit(".", 1)[0]


def _pack_dir(name: str):
    return files(_MC_ROOT).joinpath("packs", name)


# Packs are discovered, never named by a constant: scan packs/ once and group every pack by its meta.json
# `mc_version`. A version's vanilla pack (source == "vanilla") is its base; the rest (datapacks/mods like
# BACAP) are its overlays, keyed by namespace. Folder names don't matter.
_DISCOVERED: dict[str, dict[str, tuple[str, str]]] | None = None


def _discover() -> dict[str, dict[str, tuple[str, str]]]:
    """{mc_version: {namespace: (dir_name, source)}} for every packs/<dir> with a meta.json."""
    global _DISCOVERED
    if _DISCOVERED is None:
        found: dict[str, dict[str, tuple[str, str]]] = {}
        for entry in sorted(files(_MC_ROOT).joinpath("packs").iterdir(), key=lambda p: p.name):
            meta = entry.joinpath("meta.json")
            if not (entry.is_dir() and meta.is_file()):
                continue
            with meta.open(encoding="utf-8") as f:
                data = json.load(f)
            found.setdefault(str(data.get("mc_version")), {})[data.get("namespace")] = (entry.name, data.get("source"))
        _DISCOVERED = found
    return _DISCOVERED


def version_key(version: str) -> tuple:
    """Sort key putting Minecraft versions in release order ("26.1.2" < "26.2" < "26.10")."""
    return tuple(int(part) if part.isdigit() else part for part in version.split("."))


def minecraft_versions() -> list[str]:
    """Every Minecraft version the apworld can generate for (it has a vanilla pack), oldest first."""
    return sorted((version for version, packs in _discover().items()
                   if any(source == "vanilla" for _, source in packs.values())), key=version_key)


def base_pack(version: str) -> str:
    """The vanilla base pack's directory name for ``version`` (the one with source == "vanilla")."""
    for name, source in _discover().get(version, {}).values():
        if source == "vanilla":
            return name
    raise FileNotFoundError(
        f"No vanilla content pack with meta.mc_version == {version!r} found in packs/ "
        f"(dump one in-game and drop it in).")


def overlay_packs(version: str) -> dict[str, str]:
    """Non-vanilla packs (datapacks/mods, e.g. BACAP) for ``version``, as namespace -> dir name."""
    return {ns: name for ns, (name, source) in _discover().get(version, {}).items() if source != "vanilla"}


def pack_meta(dir_name: str) -> dict:
    """The raw meta.json of the pack directory ``dir_name`` (empty dict if it has none)."""
    meta = files(_MC_ROOT).joinpath("packs", dir_name, "meta.json")
    if not meta.is_file():
        return {}
    with meta.open(encoding="utf-8") as f:
        return json.load(f)


def _read_csv(pack_dir, filename: str):
    with pack_dir.joinpath(filename).open(mode="r", encoding="utf-8-sig") as f:
        import csv
        return list(csv.DictReader(f))


def _load_items() -> dict[str, MCItemData]:
    """AP item classifications/counts live with the apworld (minecraft/content/items.csv), not in a
    content pack: they are randomizer-design decisions (a diamond is progression in any MC version),
    so they are version-independent and shared across packs. The pack still says *which* items exist
    and how to get them (acquisition.json)."""
    items = {}
    for index, row in enumerate(_read_csv(files(__package__), "items.csv")):
        items[row["name"]] = MCItemData(
            id=BASE_ID_ITEMS + index,
            classification=_CLASS_MAP.get(row["classification"], ItemClassification.filler),
            count=int(row["count"]),
        )
    return items


def _load_knowledges() -> dict[str, MCKnowledgeData]:
    """Read content/knowledges.csv — one row per Knowledge gate, keyed by the BARE name.

    Like items.csv this is apworld design data, not pack data: the AP classification/count of a gate is
    version-independent. What the station/container rows gate *is* pack data, and it comes from the
    dumped containers.json (``/aem dump containers``) — the rows here only say the gate exists, what
    category it belongs to, and how it is shuffled.

    Row ORDER is the AP item id (id = index), so rows are only ever appended: inserting one in the
    middle renumbers every gate after it.
    """
    knowledges = {}
    for index, row in enumerate(_read_csv(files(__package__), "knowledges.csv")):
        name = row["name"].strip()
        knowledges[name] = MCKnowledgeData(
            id=BASE_ID_KNOWLEDGE + index,
            name=name,
            category=row["category"].strip(),
            classification=_CLASS_MAP.get(row["classification"], ItemClassification.filler),
            count=int(row["count"]),
        )
    return knowledges


def load_containers(pack_name: str) -> list[dict]:
    """Read a pack's containers.json (``/aem dump containers``): every block that opens a GUI or holds
    items, with the facts the gates are built from — ``kind`` (station/container), ``block_entity`` and
    ``recipe_station``. Missing file -> no station/container gates from this pack.

    Returned raw: which blocks share a Knowledge is a design decision made by
    ``tools/build_knowledges.py`` (offline, into knowledges.csv) and by ``data.py`` (at load), not a
    pack fact.
    """
    path = _pack_dir(pack_name).joinpath("containers.json")
    if not path.is_file():
        return []
    with path.open(encoding="utf-8") as f:
        return json.load(f)


# Blocks that hold an item without being anything you would call storage. They are dumped (their block
# entity really is a Container) but a gate on them is noise, so they mint no Knowledge.
SKIP_GATE_BLOCKS = frozenset({"minecraft:jukebox", "minecraft:decorated_pot"})


def _gate_signature(record: dict) -> tuple:
    """What makes two blocks 'the same thing' for gating: same block entity, same recipe station."""
    return (record.get("block_entity"), record.get("recipe_station"))


def knowledge_groups(records: list[dict]) -> dict[str, list[str]]:
    """Group dumped blocks into gates: group name -> the block ids sharing one Knowledge.

    Grouping is derived from the dump's own facts, so a new MC version or a mod needs no hand-editing:

    1. **Variant prefix** — strip a leading ``word_`` and adopt the remainder when that is itself a
       dumped block with the same signature: ``chipped_anvil`` -> ``anvil``,
       ``waxed_exposed_copper_chest`` -> ``exposed_copper_chest`` -> ``copper_chest``,
       ``soul_campfire`` -> ``campfire``, the 16 dyed shulker boxes -> ``shulker_box``. Comparing the
       signature is what stops ``blast_furnace`` collapsing into ``furnace``: they run different
       recipes, and the logic has to tell them apart.
    2. **Same block entity** — what is left groups by signature when one covers several bases, i.e. the
       same block in several woods (the 12 shelves), named by the id segments they share (``shelf``).

    Shared by ``tools/build_knowledges.py`` (which writes the rows) and ``data.py`` (which maps blocks
    and recipe stations onto them), so the two can never drift.
    """
    by_id = {record["block"]: record for record in records if record["block"] not in SKIP_GATE_BLOCKS}

    def reduce_once(block_id: str) -> str | None:
        namespace, _, path = block_id.partition(":")
        if "_" not in path:
            return None
        candidate = f"{namespace}:{path.split('_', 1)[1]}"
        if candidate not in by_id or _gate_signature(by_id[candidate]) != _gate_signature(by_id[block_id]):
            return None
        return candidate

    canonical: dict[str, str] = {}
    for block_id in by_id:
        seen, current = {block_id}, block_id
        while (nxt := reduce_once(current)) is not None and nxt not in seen:
            seen.add(nxt)
            current = nxt
        canonical[block_id] = current

    by_signature: dict[tuple, set[str]] = {}
    for block_id, base in canonical.items():
        if by_id[block_id].get("block_entity") is None:
            continue  # nothing to key on; rule 1 is all we have
        by_signature.setdefault(_gate_signature(by_id[block_id]), set()).add(base)

    groups: dict[str, list[str]] = {}
    for block_id, base in canonical.items():
        bases = by_signature.get(_gate_signature(by_id[block_id]), {base})
        name = _common_suffix(sorted(bases)) if len(bases) > 1 else base
        groups.setdefault(name, []).append(block_id)
    return {name: sorted(blocks) for name, blocks in sorted(groups.items())}


def _common_suffix(block_ids: list[str]) -> str:
    """The trailing ``_``-separated segments every id shares (``*_shelf`` -> ``minecraft:shelf``)."""
    namespace = block_ids[0].split(":", 1)[0]
    parts = [block_id.split(":", 1)[1].split("_") for block_id in block_ids]
    shared: list[str] = []
    for index in range(1, min(len(p) for p in parts) + 1):
        segment = {p[-index] for p in parts}
        if len(segment) != 1:
            break
        shared.insert(0, segment.pop())
    return f"{namespace}:{'_'.join(shared)}" if shared else block_ids[0]


# Blocks whose gate predates the containers dump and is named after the ACTIVITY rather than the block.
# Without this the generated rows would mint "Brewing Stand"/"Enchanting Table" beside the "Brewing"/
# "Enchanting" gates that already cover those blocks — two Knowledges for one block, and the classic
# ones silently stop gating the block's use.
GATE_NAME_ALIASES = {
    "minecraft:brewing_stand": "Brewing",
    "minecraft:enchanting_table": "Enchanting",
}


def gate_knowledge_name(group: str) -> str:
    """``minecraft:blast_furnace`` -> ``Blast Furnace`` (the bare name knowledges.csv stores)."""
    alias = GATE_NAME_ALIASES.get(group)
    return alias if alias else group.split(":", 1)[-1].replace("_", " ").title()


def _load_entities(pack_dir) -> dict[str, MCMobData]:
    """Read a pack's entities.json (dumped from the running game by ``/aem dump entities``), keyed by
    the display name derived from the game_id via ``_prettify`` ("minecraft:wither_skeleton" ->
    "Wither Skeleton") — the name every consumer uses (boss_list, mob_spawn_lock, kill locations,
    Entity Unlock labels). The list order is the stable Entity Unlock item id (id = index).

    Each record carries only game-derived facts (category / region / biomes / breedable / tameable /
    leashable); the unlock's AP classification is NOT here — it is derived per-seed from the goal (see
    ``MCWorld._mob_classification``), the same way structure unlock classifications are."""
    mobs = {}
    with pack_dir.joinpath("entities.json").open(encoding="utf-8") as f:
        rows = json.load(f)
    for index, row in enumerate(rows):
        game_id = row["game_id"]
        mobs[_prettify(game_id)] = MCMobData(
            id=index,
            category=row["category"],
            region=row["region"],
            breedable=bool(row["breedable"]),
            tameable=bool(row["tameable"]),
            leashable=bool(row["leashable"]),
            game_id=game_id if ":" in game_id else f"minecraft:{game_id}",
            biomes=tuple(row.get("biomes") or ()),
            can_wear_head=bool(row.get("can_wear_head", True)),
        )
    return mobs


def _prettify(game_id: str) -> str:
    """Display label from a structure game_id: 'ancient_city' -> 'Ancient City',
    'twilightforest:hollow_hill' -> 'Hollow Hill'. Purely cosmetic — the game_id is the key
    everywhere; this is only what the YAML structure_unlock option and the AP item label show."""
    bare = game_id.split(":")[-1]
    return " ".join(word[0].upper() + word[1:] for word in bare.split("_") if word)


def _struct_record(row: dict, sid: int) -> MCStructureData:
    # The dump leaves vanilla game_ids bare ("ancient_city") and namespaces mod/datapack ones
    # ("twilightforest:hollow_hill"); only bare ones get the implicit minecraft: namespace for the mod.
    game_id = row["game_id"]
    return MCStructureData(
        id=sid,
        region=row["region"],
        game_id=game_id if ":" in game_id else f"minecraft:{game_id}",
        label=_prettify(game_id),
        blocks=tuple(row.get("blocks", ())),
        block_chances=tuple(sorted(row.get("block_chances", {}).items())),
    )


def _load_structures(pack_dir) -> dict[str, MCStructureData]:
    """Read a pack's structures.json, keyed by game_id (the stable identifier; the display name is
    derived via prettify). The list order is the stable Structure Unlock item id (id = index)."""
    structs = {}
    with pack_dir.joinpath("structures.json").open(encoding="utf-8") as f:
        rows = json.load(f)
    for index, row in enumerate(rows):
        structs[row["game_id"]] = _struct_record(row, index)
    return structs


def load_structure_groups(pack_names, structures: dict) -> dict[str, tuple[str, ...]]:
    """Biome variants of one structure, as the game groups them: a structure tag (tags.json
    ``structure``) whose members are all ``<tag>`` or ``<tag>_<variant>`` (``#minecraft:village`` ->
    village_plains, village_desert…). Tags that only collect unrelated structures (``#dolphin_located``,
    the map tags) fail that test. Display label -> member game_ids (``structures`` keys), sorted; only
    groups with at least two of this version's structures. A content pack joins a group by adding
    to its tag."""
    raw: dict[str, list] = {}
    for pack_name in pack_names:
        path = _pack_dir(pack_name).joinpath("tags.json")
        if path.is_file():
            with path.open(encoding="utf-8") as f:
                for tag, members in json.load(f).get("structure", {}).items():
                    raw.setdefault(tag, []).extend(members)
    groups: dict[str, tuple[str, ...]] = {}
    for tag, members in raw.items():
        base = tag.removeprefix("minecraft:")
        gids = sorted({m.removeprefix("minecraft:") for m in members} & set(structures))
        if len(gids) >= 2 and all(g == base or g.startswith(base + "_") for g in gids):
            groups[_prettify(base)] = tuple(gids)
    return groups


def load_structures(pack_name: str, id_start: int = 0) -> dict[str, MCStructureData]:
    """Read one pack's structures.json (keyed by game_id), assigning Structure-Unlock ids from
    ``id_start`` in list order. A pack with no structures.json (a manifest-only datapack like BACAP,
    or any mod that adds no worldgen structures) yields ``{}`` — the caller layers these onto the
    vanilla base, so an overlay pack contributes only the structures it actually defines."""
    path = _pack_dir(pack_name).joinpath("structures.json")
    if not path.is_file():
        return {}
    with path.open(encoding="utf-8") as f:
        rows = json.load(f)
    return {row["game_id"]: _struct_record(row, id_start + index) for index, row in enumerate(rows)}


def _root_tab(manifest: dict, advancement_id: str) -> str:
    """The tab an advancement shows on in game: the ``tab`` of the root of its parent chain. A datapack
    can reparent an advancement onto another tab (BACAP hangs ``minecraft:nether/all_effects`` under
    its "Super Challenges" tab), so the id path alone is not enough. The walk stops at a missing parent
    or a cycle; the advancement's own tab is the fallback when that root has none."""
    seen = {advancement_id}
    current = advancement_id
    while (parent := manifest[current].get("parent")) in manifest and parent not in seen:
        seen.add(parent)
        current = parent
    return manifest[current].get("tab") or manifest[advancement_id].get("tab") or ""


def load_manifest_advancements(pack_name: str, id_base: int, region: str = "Overworld",
                               reserved: frozenset = frozenset(),
                               skip_game_ids: frozenset = frozenset(),
                               skip_tabs: frozenset = frozenset(),
                               challenge_tabs: frozenset = frozenset(),
                               skip_frame_tabs: dict | None = None,
                               collision_suffix: str = ""
                               ) -> dict[str, MCLocationData]:
    """Advancement locations for a manifest-only pack (a mod / datapack with no CSVs, e.g. BACAP).

    ``skip_game_ids`` are advancement ids the pack *rewrites* rather than adds (BACAP's
    ``minecraft:`` overrides reuse the existing vanilla locations), so they get no new location.

    ``skip_tabs`` are whole advancement *tabs* that aren't real, player-earnable checks and so
    become no location at all (BACAP's ``statistics`` tab auto-grants from scoreboard counters, and
    its ``technical`` tab is hidden datapack plumbing). Every ``frame=challenge`` advancement is
    flagged ``challenge=True`` so the ``challenge_sanity`` option can gate it — BACAP scatters
    challenge tiles across most tabs (mining/monsters/adventure/…), not only its ``challenges`` /
    "Super Challenges" tab. ``challenge_tabs`` additionally flags whole tabs as challenge (kept for
    any challenge-tab advancement whose frame isn't literally ``challenge``).

    ``skip_frame_tabs`` maps a tab to the frames within it that aren't real checks — used for BACAP's
    overview ``bacap`` tab, whose ``goal`` (per-tab Milestones) and ``challenge`` (Advancement Legend)
    entries are aggregate markers earned by completing other advancements, not player-earnable on
    their own, while the same tab's ``task`` entries (Getting Wood, Time to Mine, …) stay real checks.

    The advancement *id* is the location's game_id (what the mod reports); the location name is the
    coherent ``Advancement: <title>`` (the datapack's literal display title). A title that collides
    with a ``reserved`` name (a vanilla location) or an earlier one gets ``collision_suffix``
    appended (e.g. ``Advancement: Over-Overkill (BACAP)``). The unique
    ``Advancement: <namespace>/<path>`` is the fallback when the title is missing or the suffixed
    name still collides. All locations share one ``region`` —
    the compiled criteria / parent-chain rule supplies the dimension gating — and get stable ids
    from ``id_base`` (the kept ids in sorted order, so the mapping is deterministic across runs)."""
    with _pack_dir(pack_name).joinpath("manifest.json").open(encoding="utf-8") as handle:
        manifest = json.load(handle)
    skip_frame_tabs = skip_frame_tabs or {}
    used = set(reserved)
    locations: dict[str, MCLocationData] = {}
    for advancement_id in sorted(manifest):
        if advancement_id in skip_game_ids:
            continue
        entry = manifest[advancement_id]
        tab = entry.get("tab")
        frame = entry.get("frame")
        if tab in skip_tabs or frame in skip_frame_tabs.get(tab, ()):
            continue
        # Skips go by the id's own tab (``technical`` plumbing stays out wherever it hangs); the
        # stored tab is the in-game one, the root of the parent chain.
        tab = _root_tab(manifest, advancement_id)
        title = entry.get("title")
        location_name = f"{ADVANCEMENT_PREFIX}{title}" if title else None
        if location_name in used and collision_suffix:
            location_name += collision_suffix
        if location_name is None or location_name in used:
            location_name = f"{ADVANCEMENT_PREFIX}{advancement_id.replace(':', '/')}"
        used.add(location_name)
        locations[location_name] = MCLocationData(
            id=id_base + len(locations),
            category=MCLocationCategory.ADVANCEMENT,
            region=region,
            game_id=advancement_id,
            challenge=frame == "challenge" or tab in challenge_tabs,
            tab=tab,
        )
    return locations


def load_manifest_removed(pack_name: str) -> frozenset[str]:
    """Advancement ids this pack defines but strips of any DISPLAY — a datapack deleting one it
    inherits, rather than rewriting it.

    BACAP does this to ``minecraft:husbandry/obtain_netherite_hoe``: it replaces the vanilla file
    with no title, no parent and a single ``minecraft:impossible`` criterion, then ships its own
    "Serious Dedication" (wear out a diamond hoe) under a new id. An advancement with no display is
    one a player can neither see nor earn, so it must not be a check while this pack is on — left in,
    it is an unwinnable location, and one the trigger compiler reads as FREE besides (an impossible
    criterion defers to the parent chain, and the rewrite has no parent either).

    The title is the signal, NOT the impossible trigger: 63 of BACAP's own advancements are
    all-impossible and perfectly earnable — the datapack grants those from its own scoreboard logic,
    which is exactly why the compiler defers them to the parent chain instead of refusing them."""
    with _pack_dir(pack_name).joinpath("manifest.json").open(encoding="utf-8") as handle:
        manifest = json.load(handle)
    return frozenset(gid for gid, entry in manifest.items() if not entry.get("title"))


def load_manifest_challenge(pack_name: str) -> dict[str, bool]:
    """``{advancement_id: frame == "challenge"}`` for every advancement in the pack's manifest.

    Used to honour a datapack's *rewritten* frame on a reused vanilla location: when BACAP is on it
    may promote a vanilla ``goal``/``task`` to a ``challenge`` (or demote one), and the
    ``challenge_sanity`` gate must follow whichever manifest supplies the logic this seed."""
    with _pack_dir(pack_name).joinpath("manifest.json").open(encoding="utf-8") as handle:
        manifest = json.load(handle)
    return {advancement_id: entry.get("frame") == "challenge"
            for advancement_id, entry in manifest.items()}


def load_manifest_titles(pack_name: str) -> dict[str, str | None]:
    """``{advancement_id: display title}`` for every advancement in the pack's manifest."""
    with _pack_dir(pack_name).joinpath("manifest.json").open(encoding="utf-8") as handle:
        manifest = json.load(handle)
    return {advancement_id: entry.get("title") for advancement_id, entry in manifest.items()}


def load_manifest_tabs(pack_name: str) -> dict[str, str]:
    """``{advancement_id: root tab}`` for every advancement in the pack's manifest (see ``_root_tab``).
    Lets a reused vanilla location follow the tab a datapack's rewrite moves it to."""
    with _pack_dir(pack_name).joinpath("manifest.json").open(encoding="utf-8") as handle:
        manifest = json.load(handle)
    return {advancement_id: _root_tab(manifest, advancement_id) for advancement_id in manifest}


def _load_mob_kill_locations(mobs: dict[str, MCMobData]) -> dict[str, MCLocationData]:
    locations = {}
    for name, mob in mobs.items():
        if mob.category == MCEntityCategory.BOSS:
            continue
        locations[f"{ENTITY_KILL_PREFIX}{name}"] = MCLocationData(
            id=BASE_ID_LOC_MOB_KILL + mob.id,
            category=MCLocationCategory.MOB_KILL,
            region=mob.region,
            game_id=mob.game_id,
        )
    return locations


def _load_boss_kill_locations(mobs: dict[str, MCMobData]) -> dict[str, MCLocationData]:
    locations = {}
    for name, mob in mobs.items():
        if mob.category != MCEntityCategory.BOSS:
            continue
        locations[f"{BOSS_KILL_PREFIX}{name}"] = MCLocationData(
            id=BASE_ID_LOC_BOSS_KILL + mob.id,
            category=MCLocationCategory.BOSS_KILL,
            region=mob.region,
            game_id=mob.game_id,
        )
    return locations


@dataclass
class ContentRegistry:
    """Parsed records of one content pack (multi-pack merging arrives with the manifest work)."""
    items: dict[str, MCItemData]
    knowledges: dict[str, MCKnowledgeData]
    mobs: dict[str, MCMobData]
    structures: dict[str, MCStructureData]
    advancements: dict[str, MCLocationData]
    mob_kill_locations: dict[str, MCLocationData]
    boss_kill_locations: dict[str, MCLocationData]


def load_pack(name: str) -> ContentRegistry:
    pack_dir = _pack_dir(name)
    items = _load_items()
    mobs = _load_entities(pack_dir)
    structures = _load_structures(pack_dir)
    return ContentRegistry(
        items=items,
        knowledges=_load_knowledges(),
        mobs=mobs,
        structures=structures,
        # Advancements are loaded from the pack's manifest.json (the same data-driven source the
        # trigger compiler reads), not a CSV — every advancement is placed in the Overworld region
        # and its compiled rule supplies the real dimension gating via access_region (see
        # logic.acquisition). frame=challenge advancements are flagged so challenge_sanity gates.
        advancements=load_manifest_advancements(name, BASE_ID_LOC_ADVANCEMENT, region="Overworld"),
        mob_kill_locations=_load_mob_kill_locations(mobs),
        boss_kill_locations=_load_boss_kill_locations(mobs),
    )
