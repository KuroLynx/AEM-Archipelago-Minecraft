# v0.7.0 fixes plan (player report "Issues in 0.7.0")

Source: the players' list `fixes_for_0.7.0.md` (titles below are kept exact). Base:
`release/v0.7.0` at 9fec34f (= v0.7.0-rc.6).

Method: read-only code review only. Nothing was run: no Generate, no build, no `why_rule.py`, no
in-game test. Every line number is from 9fec34f. Facts marked "unverified" still need a check.

The apworld logic is the owner's own rewrite (memory: logic-overhaul-user-owned). Logic batches
(A, B, C, D) and the S3 logic change wait for the owner's go-ahead.

How to use this file: one branch per batch (or per tightly-related group). Tick an item only once
its **Verify** passes on all three versions (`--mc 26.1.2`, `--mc 26.2`, `--mc 26.3`).

```
python tools/why_rule.py [--mc 26.3] [--without "<item>"] "<advancement name prefix>" ...
```

Entry format: **Title** / Cause / Fix / vs player (Same, Differs, Refuted) / Effort, risk / Verify.

---

## Decisions (owner, 2026-12-01)

- **Q1. Nether portal can be cast with a water bucket.** The cast route is glitch-only on purpose
  (F18, commit 5ee16c9, `__init__.py:438-449`); the player would make it strict.
  **Decided:** keep glitch-only (F18 stands). No change.
- **Q2. The BACAP tab root is not a check.** It is a free sphere-0 location (criterion `location`
  with empty conditions, in all 3 BACAP packs); the player would remove it.
  **Decided:** keep it as a location. No change.
- **Q3. Desert well (item "Monster rooms and desert wells are found by exploring").** Ours: strict
  Biome Finder (policy). Player: plain exploring.
  **Decided:** Biome Finder in strict (our fix). Monster rooms free.
- **Q4. M3 BACAP rewards.** Ours: the marker lives in the scoreboard. Player: read back and retry
  every second.
  **Decided:** marker in the scoreboard (our fix).
- **Q5. M6 goal tiles blue on collect.** F37 (2c983f6) made the blue state on purpose; the player
  removes it.
  **Decided:** remove the blue on collect (players' design change), together with the saved-kills fix.
- **Q6. S3 igloo basement.** Player: worldgen gives every igloo a basement. Ours: logic change.
  **Decided:** logic change, igloo villager route glitch-only; no worldgen change.
- **Q7. S4 zombie/skeleton pickup on every difficulty.** Player: change the game. Ours: make "Rock,
  Paper, Shears!" glitch-only.
  **Decided:** game change (players' fix): same pickup roll on every difficulty for zombies and
  skeletons.
- **Q8. An emerald is priced like any other item.** Player also adds ore veins and raids to the
  bulk strict price.
  **Decided:** bulk strict stays sell-only (DNF growth risk, cf. the 20 GB villager_without_village
  incident).
- **Q9. Trades with several professions take several villagers.** Player: village or villager
  breeding. Ours: village or curing (zombie villager + brewing).
  **Decided:** village or curing (our fix).

---

## Refuted

- **Loot only some villages have is not a sure thing.** Each village kind is its own structure
  (`minecraft_aem/constants.py:68-72`; `structure(village_taiga)` at `acquisition.py:803-822`). The
  mod's finder locates each kind on its own (`StructureFinderService.java:116-130`,
  `HolderSet.direct`). The player's fix would wrongly demote taiga-, desert- and snowy-only routes.
  No change.

## Declined (owner, 2026-12-01)

- ~~[ ]~~ **Nether portal can be cast with a water bucket** - No change (Q1 decided: keep).
- ~~[ ]~~ **The BACAP tab root is not a check** - No change (Q2 decided: keep).

---

## T. Tooling (do first: the mod batches depend on it)

- [ ] **check_mixin_targets reads @Accessor and @Invoker again**
  - Cause: the regex at `tools/check_mixin_targets.py:280` uses `(\w+)`; `$` never matches, so
    `archipelago_euclesia$...` names are skipped.
  - Fix: `([\w$]+)`, and strip up to `$` in the implicit-name branch.
  - vs player: Same.
  - Effort, risk: S, none.
  - Verify: run the tool on all 3 versions. The player says +10 refs per version, all resolve
    (unverified).

---

## A. Curated tables (S each, low risk, no re-dump; `acquisition.py` / `tables.py`)

Shared cause: the hand entries in `_EFFECT_SOURCE` (A4, A5, A6) and `can_breath_underwater` share the
same gaps. Fix them together.

- [ ] **A1. A bell is only found in a village**
  - Cause: bell has no recipe, so `_natural_origin` makes it free (`acquisition.py:2349-2351`).
  - Fix: `"bell": ("palette", ())` in `_BLOCK_ONLY_FROM` (`acquisition.py:211`); the village list
    comes from `structures.json`. The smith trade route stays.
  - vs player: Same (ours is derived, not hard-coded).
  - Verify: Hell's Bells.
- [ ] **A2. Cobwebs are found in mansions, not in villages**
  - Cause: `_BLOCK_ONLY_FROM["cobweb"]` (`acquisition.py:227`) lacks `S_MANSION`.
    `_BLOCK_GATE["cobweb"]` (`tables.py:328-329`) uses `any_village()`, but no village palette has
    cobweb, and it lacks trial chambers.
  - Fix: add the mansion; `_BLOCK_GATE["cobweb"] = h._block_origin_node("cobweb") or Const(False)`
    (one source of truth).
  - vs player: Same intent; ours removes the duplicate list.
  - Verify: Eeuuwww!, string, Spider Smasher, Fishy Business.
- [ ] **A3. An iron golem is also found caged at a pillager outpost**
  - Cause: `constructed_mobs[E_IRON_GOLEM]` (`acquisition.py:717-720`) has no outpost route (the
    allay at :594 has one).
  - Fix: add `structure(S_PILLAGER_OUTPOST)`. First check the cage weight in
    `template_pool/pillager_outpost/features`; use `glitch_only` if it is under 0.30.
  - vs player: Same (the player ignores the odds).
  - Verify: Kill Entity: Iron Golem, Rekt!.
- [ ] **A4. Conduit power takes the prismarine frame**
  - Cause: `tables.py:237` asks for the conduit only.
  - Fix: conduit + bulk-priced prismarine, prismarine_bricks, dark_prismarine, sea_lantern
    (`_BULK_COUNT` 16) + Overworld. Same frame in `can_breath_underwater` (`acquisition.py:1082-1086`).
  - vs player: Same.
  - Verify: Moskstraumen, Elder Guardian kill.
- [ ] **A5. A conduit doesn't give water breathing**
  - Cause: `tables.py:261` lists the conduit.
  - Fix: remove it there. Keep the conduit in `can_breath_underwater` (that is survival).
  - vs player: Same.
  - Verify: Marine Marauder.
- [ ] **A6. Water breathing from a turtle shell takes the head slot**
  - Cause: the same entry has no slot check.
  - Fix: add `slot_group("armor_head")` (`acquisition.py:547`) there and in the
    `can_breath_underwater` turtle route.
  - vs player: Same.
  - Verify: Marine Marauder with inventory_lock.

---

## B. Acquisition pricing (medium risk, fill shifts; Generate all 3 versions, one run at a time)

- [ ] **B1. A stack of wheat is farmed, not looted**
  - Cause: wheat has a hay recipe and mines from block wheat. The placed_only self-mine branch
    (`acquisition.py:1925-1951`) catches it, so the `_PLANTED_CROPS` seed origin (:2272) is never
    reached. Bulk keeps only chests (igloo, shipwreck).
  - Fix: add `and block not in _PLANTED_CROPS` at :1925; price the seed under `bulk_mode(False)` in
    `_block_origin_node`. Only wheat has this shape.
  - vs player: Same.
  - Verify: Hay there!, Bake Bread, Happy Birthday!.
- [ ] **B2. Grass drops wheat seeds in logic**
  - Cause: one-break odds 0.125 / 0.234 are under `_GLITCH_CHANCE` 0.30 (`acquisition.py:515`), so the
    source is flimsy at :1965 and `_demote` keeps only village chests. 7 entries are affected
    (wheat_seeds x4 from grass/fern, red and brown mushroom from mushroom blocks, poisonous_potato).
  - Fix (one line): `flimsy = unreliable(...) and dry`, where `dry` = the `_BLOCK_ONLY_FROM` kind is
    structures or palette (same as `runs_dry`).
  - vs player: Same.
  - Verify: Happy Birthday!, Bake Bread, breeding, poisonous potato, mushroom advancements.
- [ ] **B3. Milk takes a cow, goat or mooshroom, not a lucky chest**
  - Cause: the bucket branch (`acquisition.py:1720-1732`) ORs the mob route with
    `_acquire_from_sources`, whose only source is Trial Chambers 0.249. `_demote` (:2055-2070) keeps
    it and sets `_sourced_loose` (:2050), which demotes cake.
  - Fix at the shared point: `_acquire_from_sources(base, extra=())` takes dependable extra routes
    before `_demote`; the bucket branch passes them. The creeper-disc branch (:1691-1697) has the
    same bug class.
  - vs player: Same effect; ours is general.
  - Verify: Milk does your body good, Happy Birthday!, The Lie.
- [ ] **B4. A stack of cat drops takes bred cats**
  - Cause: bulk only runs dry `_GENERATED_ONCE_MOBS` (:1885-1886). The witch hut cat
    (`acquisition.py:593`) feeds 64 string.
  - Fix: in bulk, cat drops = defeat + `can_breed` (`_BRED_FOR_BULK = {E_CAT}`). `runs_dry` would
    not work.
  - vs player: Same.
  - Verify: Spider Smasher with spiders locked.
- [ ] **B5. A wither skeleton skull drops from wither skeletons**
  - Cause: the drop (0.055) is flimsy. The charged-creeper gameplay table reads chance 1.0 and counts
    as dependable (`_gameplay_node` :2499-2505), so `_demote` (:2067) drops the skeleton drop.
  - Fix: at :2042, mark `_CHARGED_CREEPER_VICTIM` tables glitchy too; fix the stale comment at
    :47-48.
  - vs player: Same. Side effect: creeper, zombie, skeleton and piglin heads get `_sourced_loose`.
  - Verify: Spooky Scary Skeleton, the Wither chain, head and firework-star advancements.
- [ ] **B6. An emerald is priced like any other item** (Q8 decided)
  - Cause: strict emerald = `can_sell_to_villager` only (`acquisition.py:1661-1664`), though chests
    are dependable (shipwreck 0.84, buried treasure 0.70, villages 0.49).
  - Fix: `_trade_currency` (:1356) acquires emerald in `bulk_mode`; non-bulk strict =
    any_of(sell, `_acquire_from_sources`).
  - vs player: Differs: bulk strict stays sell-only (Q8).
  - Effort, risk: M, medium. Measure BACAP compile time and memory.
  - Verify: Blackberry Market, trade-priced items, What a Deal.
- [ ] **B7. A crop takes farmland, from a hoe or a village's farms** (depends on B1 + B2; land
  together)
  - Cause: `_block_origin_node` (:2271-2277) returns acquire(seed) with no hoe. Only `_price_place`
    (`criteria.py:1256-1263`) adds `K_HOE`. Souperman = Mineshaft beetroot seeds (0.35) + bowl.
  - Fix: `RuleHelper.farmland()` = any_of(knowledge(K_HOE), `palette_structure(s, "farmland")` for
    active structures with farmland: villages, mansion 1.0, camps 6% glitch). Use it in both places.
  - vs player: Same idea; ours is derived (it counts the mansion).
  - Effort, risk: M, medium. Every crop item gets stricter; Hoe Handling gets more central.
  - Verify: Souperman, Bake Bread, plant_seed, A Balanced Diet, breeding.

---

## C. Criteria compiler (`minecraft_aem/logic/criteria.py`)

Shared root: `_entity` (`criteria.py:729-748`) reads `nbt` only for `{Inventory:`, `dimpen_` and the
falling_block `BlockState`. Other SNBT is dropped silently and is not counted in `unread` (`nbt` is
in `_ENTITY_KEYS`), so `tools/audit_predicate_coverage.py` cannot flag it. Fix once: a small SNBT
reader in `_entity`, and count unparsed nbt shapes in `self.unread`. C1-C4 build on it.

- [ ] **C1. A named mob takes a name tag and an anvil**
  - Cause: `CustomName` on `player_killed_entity` (Slenderman, The one and true Johnny) is ignored;
    the `custom_name` component (:953-954) covers items only.
  - Fix: `CustomName` and role != self -> carried name_tag + anvil.
  - vs player: Same.
  - Verify: Slenderman, The one and true Johnny.
- [ ] **C2. Trades with several professions take several villagers** (Q9 decided)
  - Cause: Businessman has 13 `villager_trade` criteria that pin the VillagerData profession. The
    villager role is self (:294) and nbt is ignored.
  - Fix: `requirements()` collects pinned professions per AND-group; 2+ ->
    `_call("several_villagers")` = any_of(any_village, zombie villager + K_BREWING).
  - vs player: Differs: curing instead of breeding (Q9).
  - Effort, risk: M, medium.
  - Verify: Businessman, Master Trader, Stockbroker.
- [ ] **C3. A potion arrow takes a tipped arrow of that potion**
  - Cause: String Shot / Poison Dart `direct_entity` arrow nbt `potion_contents` is ignored, so they
    cost a bow + plain arrows (:1027 -> :1319). Also `_item` tipped_arrow (:908-910) prices only the
    potion; it misses the lingering step (dragon_breath, End), the arrows and the mob drops.
  - Fix: parse the potion in `_entity`. tipped_arrow = brew p + dragon_breath + arrow, OR defeat the
    skeleton variant that carries p (stray slowness, bogged poison, parched weakness: from memory,
    verify in the jars or make the dump record `set_potion`). Trial chests and the fletcher's random
    offer are glitch_only.
  - vs player: Same.
  - Effort, risk: M, medium (String Shot becomes End-gated).
  - Verify: String Shot, Poison Dart.
- [ ] **C4. A passenger in a vehicle takes that mob**
  - Cause: Hey! You two should kiss! `looking_at` boat nbt `Passengers` is ignored (:1039; boat tag
    :817-821). Only the structured `passenger` key is read (:770).
  - Fix: regex the `Passengers` ids -> `need("entity", n)`. Grep the manifests for other
    `Passengers` nbt.
  - vs player: Same.
  - Verify: Hey! You two should kiss!.
- [ ] **C5. A TNT kill takes flint and steel or a fire charge**
  - Cause: `_price_projectile("tnt")` (:1316, :1323-1326) and the `is_explosion` gate
    (`tables.py:94-96`) = acquire(tnt) only.
  - Fix: `own_tnt()` = tnt + (flint_and_steel or fire_charge), used in both.
  - vs player: Same (both skip the Flame bow; safe).
  - Verify: Revenge!, Demolitions Expert, Multiclassed.
- [ ] **C6. Fishing and sleeping take the Overworld**
  - Cause: `slept_in_bed` implies only white_bed (:224). `fishing_rod_hooked` implies the rod only and
    ignores the item (:269). Fishing loot tables cost only the rod (`acquisition.py:2492-2493`).
  - Fix: Overworld need on `slept_in_bed`; Overworld only when the hooked criterion names an item
    (hooking an entity needs no water); `_gameplay_node` fishing = rod + Overworld.
  - vs player: Same.
  - Verify: Fishy Business, Sweet Dreams, Treasure Hunter, Hot Reels! on a Nether start.
- [ ] **C7. Sneaking past a vibration works in any Deep Dark**
  - Cause: `criteria.py:231` makes `avoid_vibration` imply ancient_city.
  - Fix: Any(ancient_city, Overworld + Strict(biome_finder)), as `_location` does for a biome
    (:843-856).
  - vs player: Same.
  - Verify: Sneak 100.
  - Side leak: see D4.
- [ ] **C8. A mined stat takes breaking the block, not its item**
  - Cause: `criteria.py:1047-1048` turns a mined stat into `_item(block)`, so nether_gold_ore needs
    Silk Touch.
  - Fix: new need kind `mine`: `_mining_node(path, None)` + `_block_origin_node(path)` (tool kept, silk
    self-drop gate skipped).
  - vs player: Same. Also deflates `blazeandcave:mining/bulldozer`.
  - Verify: Nugget in a Biscuit, Bulldozer.
- [ ] **C9. The Wither can be fought without armor out of logic**
  - Cause: `_defeat(E_WITHER)` (`acquisition.py:1275-1283`) asks K_ARMOR + armor slots + iron without
    `strict_only` (the summon at :1245 does not).
  - Fix: wrap the three in `strict_only`.
  - vs player: Same. Fill is unchanged; only the yellow display moves.
  - Verify: Wither kill, Beaconator.
- [ ] **C10. Copper Golem Overlord takes a full suit of copper armor**
  - Cause: `minecraft:impossible` criterion; `_EXTRA_REQUIREMENT` (`tables.py:400`) = entity(copper
    golem) only.
  - Fix: add the 4 copper armor pieces + `slot_group("armor")`. First read BACAP's
    `copper_golem_overlord` function (the BACAP datapack is not on this PC; unverified that it checks
    all 4 slots).
  - vs player: Same.
  - Verify: Copper Golem Overlord.
- [ ] **C11. Monster rooms and desert wells are found by exploring** (Q3 decided)
  - Cause: `structure_located` (`acquisition.py:1115-1142`) needs Structure Finder x3 strict for
    every structure. `StructureIcons.java:63-64` says these features cannot be located.
  - Fix: short-circuit. monster_room is free (`structure()` already asks for the Overworld);
    desert_well = `strict_only(needs_biome_finder())`. Add an `S_MONSTER_ROOM` constant.
  - vs player: Monster room Same; desert well Differs (Q3).
  - Verify: the monster room and desert well advancements.

---

## D. Data and dump (group the dump changes, then ONE re-dump of `packs/minecraft_26_1_2`, `_26_2`, `_26_3`)

- [ ] **D1. An open eyeblossom grows in a Pale Garden**
  - Cause: `block_biomes.json` lists only closed_eyeblossom (all 3 versions); open falls to
    `_natural_origin` free (`acquisition.py:2345-2351`, 2324-2325).
  - Fix: in `tools/build_block_biomes.py`, a curated `_TURNS_INTO = {closed_eyeblossom:
    (open_eyeblossom,)}` that copies the biomes; re-run the tool offline on the 3 jars.
  - vs player: Same idea.
  - Verify: Eyeball Forest.
- [ ] **D2. A mob killed on fire drops cooked food**
  - Cause: `AcquisitionDump.lootItems` (`AcquisitionDump.java:336`) ignores `furnace_smelt`
    (`flags.is_on_fire`); cooked_porkchop and cooked_beef have no drops. A missing route (too
    strict), not a leak.
  - Fix: the dump records `burning_drops`; Python adds defeat + (flint_and_steel, fire_charge or
    lava_bucket) with drop-chance handling. Do not derive it in Python (false positives such as wet
    sponge).
  - vs player: Same idea.
  - Effort, risk: M, re-dump.
  - Verify: Pork Chop, High Steaks, Bacon.
- [ ] **D3. A chest is in the structures its templates place it in** (M7)
  - Cause: `AcquisitionDump.structuresFor` (:594-623) maps `village/*` chest names to all five
    villages. village_shepherd is only in snowy_shepherds_house_1 (also: armorer snowy only,
    butcher/mason savanna, fisher plains, fletcher taiga, temple desert); black_wool reads 0.50 in all
    5 villages.
  - Fix: reuse PackDump `structurePalettes` + `JigsawChances` (`PackDump.java:1145-1218`) to collect
    chest loot tables per template, weighted by house presence.
  - vs player: Same.
  - Effort, risk: M, medium (many chances shift). Re-dump + Generate on 3 versions.
- [ ] **D4. Sculk sensor data** (side leak from C7)
  - Cause: sculk_sensor is missing from the sculk_patch block lists (`PackDump.java:597`,
    `tools/build_block_biomes.py:51`), so acquire(sculk_sensor) costs only silk touch + region.
  - Fix: add sculk_sensor; re-run `build_block_biomes.py` or re-dump.

---

## E. Generation

- [ ] **G1. Knowledge tiles no longer depend on the item pool**
  - Cause: `minecraft_aem/trackers.py:186-189` counts copies from `multiworld.itempool` +
    precollected (run from `fill_slot_data`, `__init__.py:982`). Flood fill empties the pool
    (`ArchipelagoClone/Fill.py:1470`), so the tiles are skipped at :193.
  - Fix: count placed items on filled locations (move `placed` from :208 up) + pool items with
    `item.location is None` + precollected. Pool + locations without the filter double-counts on
    balanced fill.
  - vs player: Same; ours also covers `place_locked_item` (`__init__.py:590`).
  - Effort, risk: S, low.
  - Verify: flood vs balanced fill; compare the slot_data trackers.

---

## F. Mod (`archipelago-euclesia-minecraft/src/...`)

- [ ] **M1. An advancement is announced once, not once per player**
  - Cause: `SharedAdvancementService.java:119-122` and `grant()` :295-307 call vanilla `award`, which
    broadcasts in `PlayerAdvancements` `lambda$award$0` (all 3 versions).
  - Fix: `@Redirect` `PlayerList.broadcastSystemMessage` in `lambda$award$0` while
    `SharedAdvancementService.isPropagating()`.
  - vs player: Same; ours also silences the join catch-up re-announcements (:258-282).
  - Effort, risk: S, low.
- [ ] **M2. BACAP announces an advancement once, not once per player** (fold into M3)
  - Cause: same as M1.
  - Fix: add the BACAP "first message only" config function call in
    `BacapConfigService.applyIfNeeded` (:73-78). Function name unverified (no BACAP pack on this PC).
  - vs player: Same.
- [ ] **M3. BACAP rewards stay off however the world starts** (Q4 decided)
  - Cause: the marker is written to disk at once (`BacapConfigService.java:68`), but the settings are
    scoreboard state saved on world save. A crash before the save leaves a marker without settings.
  - Fix: keep the marker in the scoreboard (a fake holder in our objective).
  - vs player: Differs (Q4).
- [ ] **M4. A rebuilt structure keeps its locked mobs for their unlock**
  - Cause: `StructureReplayService.java:209` calls `placeInChunk` on the real level, and
    `ServerLevelMixin.addEntity` refuses for good. Deferral exists only in
    `WorldGenRegionMixin.java:66-87` and `StructureCaptureService.spawnEntity` :208-227.
  - Fix: `StructureReplayService.isPlacing()`; in `addEntity`, while placing and `shouldBlockStack`,
    call `deferWorldgenMob`, then refuse. Side bug: `deferWorldgenMob` keys by the root id; key by
    `firstLockedInStack(root)`.
  - vs player: Same.
  - Verify in-game: Village before Villager; outpost allay cage.
- [ ] **M5. A rebuilt structure keeps the bounding box it was placed with**
  - Cause: the rebuilt start is never stored; shipwreck pieces settle their height in `postProcess`.
  - Fix: when Rebuild finishes, call `chunk.setStartForStructure(structure, start)` (exists in all 3
    versions) and carry the reference count.
  - vs player: Same.
  - Verify in-game: Ahoy! in a rebuilt wreck.
- [ ] **M6. A goal boss killed in an earlier session still counts** (Q5 decided)
  - Cause: `GoalTracker.java:18-19` is memory only. The a741d47 fallback (:84-100) reads online
    players' stats (misses offline killers, counts trap mobs). The Bosses tile is a static
    one-criterion advancement (`RootAdvancementService` :44); `applyOnJoin` (:170-182) does not
    re-sync bosses.
  - Fix: SavedData for kills (PendingMobData pattern); `killed()` reads only it; `syncBosses(player)`
    in `applyOnJoin`. Also remove the blue goal-tile state on collect
    (`DataLogicProvider.goalState` :221-237, F37 2c983f6).
  - vs player: Same (Q5).
  - Effort, risk: S-M.
  - Verify: collected check leaves goal tiles uncoloured.
- [ ] **M8. The key binds' category shows the mod's name**
  - Cause: `AEMClient.java:42-43` registers `aem:keys`; the label is read from
    `key.category.aem.keys`, but `en_us.json:2` and :5 have `key.categories.aem.keys` (a duplicate).
  - Fix: rename and drop the duplicate.
  - vs player: Same.
  - Effort, risk: S.
- [ ] **M9. The inventory buttons are rounded on every corner**
  - Cause: `ItemIconButton.java:56-57`, :61 draw the outline one pixel off vs vanilla
    `recipe_book/button.png`.
  - Fix: sides top+2..bottom-2, 4 corner pixels, right bevel top+2..bottom-2.
  - vs player: Same.
  - Effort, risk: S.

---

## G. Suggestions

- [ ] **S1. Reconnect a dropped Archipelago session on its own** - ADOPT
  - Today: none (`ArchipelagoConnectionListener.java:60` asks for `/aem reconnect`; one retry at the
    next join, `APWorldConnector.takeJoinRetry` :58).
  - Plan: on `connectAsync`, retry at 5, 15, 30, 60 s, then every 5 min, from `END_SERVER_TICK`. Stop
    on world close, manual disconnect and `ConnectionRefused`. `IN_FLIGHT` already serializes
    (:27, :40). Tell players.
  - Effort, risk: M, medium.
- [ ] **S2. Don't ship copies of vanilla's effect icons** - ADOPT
  - Confirmed by SHA-256 against the 26.1.2, 26.2 and 26.3 client jars: 10 of 17
    `assets/aem/textures/mob_effect` files are byte-identical (absorption, haste, health_boost,
    jump_boost, luck, regeneration, resistance, saturation, speed, strength).
  - Plan: delete them; add `assets/minecraft/atlases/gui.json` single sources mapping
    `aem:mob_effect/X` to `minecraft:mob_effect/X`.
  - Effort, risk: S.
- [ ] **S3. Give every igloo its basement** - logic work (owner-approved design, Q6 decided)
  - Fix: make the igloo route glitch-only in `villager_without_village`
    (`minecraft_aem/logic/acquisition.py:1371-1382`). No worldgen change.
  - Note: Q9's `several_villagers` uses curing, consistent with this.
  - Verify: villager-priced advancements no longer take the single-igloo route.
- [ ] **S4. Let zombies and skeletons pick items up on every difficulty** - ADOPT (Q7 decided)
  - Fix: mod mixin on the zombie and skeleton spawn pickup roll (`Zombie.finalizeSpawn` /
    `AbstractSkeleton`: chance 0.55 * `getSpecialMultiplier()`, multiplier 0 under effective
    difficulty 2.0). Use half of vanilla's highest chance on every difficulty, as the players did.
  - Check the method on 26.1.2, 26.2 and 26.3 (Stonecutter); add the target to
    `check_mixin_targets` coverage.
  - Effort, risk: S.
  - Verify in-game on Easy.

---

## Side findings (not in the player report)

- sculk_sensor is free of its biome (D4).
- Master Trader pins `level:5`; the villager_trust tier is never asked (C2).
- Stockbroker pins the villager type (jungle, swamp) (C2).
- Job-site blocks are not priced for profession trades (C2).
- `cat_morning_gift` prices entity(cat) but needs a tamed cat + sleeping (B4).
- tipped_arrow misses the lingering step (dragon_breath, End), the arrows and the mob drops (C3).
- Stale comment at `acquisition.py:47-48` (B5).
- `blazeandcave:mining/bulldozer` is inflated by the mined-stat bug (C8).
- The creeper-disc branch has the milk demote bug (B3).
- `deferWorldgenMob` keys by the root id, not `firstLockedInStack(root)` (M4).
- Join catch-up re-announces advancements (M1).

---

## Verification

- Per batch: Generate on 26.1.2, 26.2 and 26.3, one at a time (memory limits).
- Mod batches: compile all 3 versions, then `tools/check_mixin_targets.py` (after T1).
- Logic items: `tools/why_rule.py` for each advancement listed in **Verify**.
- In-game: M1, M2, M3, M4, M5, M6, M8, M9, S1, S2, S4 (pickup on Easy).
- Unverified facts to check first:
  - pillager outpost cage odds (A3);
  - skeleton variant potions (C3);
  - sculk growth and sculk_sensor placement (C7, D4);
  - the `playerDestroy` tool check behind C8;
  - BACAP function names (M2, C10).
