package fr.euclesia.mcarchipelago.registry;

import fr.euclesia.mcarchipelago.archipelago.slot.APSlotData;

import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

public final class APLocationRegistry {
    private final Map<String, Long> idsByGameId = new HashMap<>();
    // The reverse of idsByGameId, for a hint alert that knows only the location: which tile it is.
    private final Map<Long, String> gameIdsById = new HashMap<>();
    private final Map<String, Long> idsByName = new HashMap<>();
    private final Map<Long, String> namesById = new HashMap<>();
    private final Set<Long> missing = new HashSet<>();
    private final Set<Long> checked = new HashSet<>();
    // Bumped whenever the checked set changes, so a cached reachability pass can tell it went stale.
    // A checked location is a FACT the logic evaluation seeds itself with (LogicEvaluation.solve):
    // however you completed it, everything gated behind it is genuinely open now. Without this
    // counter the client would only re-colour when an ITEM arrived (APItemRegistry.receivedVersion),
    // leaving the tracker showing pre-check colours until the next item happened to land.
    private volatile int checkedVersion;

    /**
     * Installs the connected slot's locations, replacing any previous slot's. Everything here is
     * session state: which game ids are checks at all differs per seed (challenge_sanity and friends
     * drop some), and which of them are done is that slot's progress. Connecting a second slot
     * without restarting the game used to inherit both, so the tracker still showed the old seed —
     * extra tiles, and checks greyed out that this slot has not made.
     *
     * <p>The Connected packet re-sends missing/checked right after this, so clearing them is safe.
     */
    public void loadSlotData(APSlotData slotData) {
        idsByGameId.clear();
        idsByGameId.putAll(slotData.locationIdsByGameId());
        gameIdsById.clear();
        idsByGameId.forEach((gameId, id) -> gameIdsById.put(id, gameId));
        missing.clear();
        checked.clear();
        checkedVersion++;
    }

    public void registerNameToId(Map<String, Long> locationIdsByName) {
        idsByName.putAll(locationIdsByName);
        locationIdsByName.forEach((name, id) -> namesById.putIfAbsent(id, name));
    }

    /** The Archipelago location name for an id (from the data package), if known. */
    public Optional<String> nameForId(long locationId) {
        return Optional.ofNullable(namesById.get(locationId));
    }

    public void replaceMissing(Collection<Long> locations) {
        missing.clear();
        missing.addAll(locations);
        // A replaced missing-set implies a different checked-set (it is the complement the server
        // sent), so anything cached off checks has to be recomputed.
        checkedVersion++;
    }

    public void markChecked(Collection<Long> locations) {
        if (checked.addAll(locations)) {
            checkedVersion++;
        }
        missing.removeAll(locations);
    }

    /** Changes whenever the checked set does; see {@link #checkedVersion}. */
    public int checkedVersion() {
        return checkedVersion;
    }

    public Optional<Long> idForGameId(String gameId) {
        return Optional.ofNullable(idsByGameId.get(gameId));
    }

    /** The game id (an advancement id) of one of this seed's locations, if it has one. */
    public Optional<String> gameIdForId(long locationId) {
        return Optional.ofNullable(gameIdsById.get(locationId));
    }

    /**
     * Whether {@code gameId} is an Archipelago check that exists this seed. Backed by the
     * slot-data {@code locations} map, which the apworld now ships active-only (options like
     * challenge_sanity / kill_sanity drop some), so this is the source of truth for "should
     * this advancement appear / be tracked".
     */
    public boolean isActiveLocation(String gameId) {
        return idsByGameId.containsKey(gameId);
    }

    /** Whether any location mapping has been loaded yet (i.e. slot data is available). */
    public boolean hasLocations() {
        return !idsByGameId.isEmpty();
    }

    public Optional<Long> idForName(String locationName) {
        return Optional.ofNullable(idsByName.get(locationName));
    }

    public boolean isChecked(long locationId) {
        return checked.contains(locationId);
    }

    public boolean isMissing(long locationId) {
        return missing.contains(locationId);
    }
}
