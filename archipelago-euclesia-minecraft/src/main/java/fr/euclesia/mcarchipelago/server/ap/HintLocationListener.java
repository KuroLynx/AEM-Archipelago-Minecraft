package fr.euclesia.mcarchipelago.server.ap;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import fr.euclesia.mcarchipelago.AEM;
import fr.euclesia.mcarchipelago.AEMDebug;
import fr.euclesia.mcarchipelago.archipelago.APEventListener;
import fr.euclesia.mcarchipelago.archipelago.ArchipelagoClient;
import fr.euclesia.mcarchipelago.net.APStateSync;
import fr.euclesia.mcarchipelago.protocol.APJson;
import fr.euclesia.mcarchipelago.protocol.APReceivedPacket;
import fr.euclesia.mcarchipelago.registry.AEMRegistries;
import fr.euclesia.mcarchipelago.server.runtime.AEMServerRuntime;
import fr.euclesia.mcarchipelago.server.session.APSessionCache;
import net.minecraft.server.MinecraftServer;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Where this slot's hinted items are waiting, so an unlock tile can say so in its description.
 *
 * <p>The server keeps every hint in the read-only data storage key {@code _read_hints_<team>_<slot>}:
 * fetched once on connect and subscribed to, so a hint anyone asks for later arrives as a
 * {@code SetReply} carrying the whole list again. Only hints for items this slot receives and has not
 * yet been sent are kept, keyed by item id, with the finder and location already turned into names —
 * a client on a dedicated server has no data package for the other games to resolve them with.
 *
 * <p>Also kept: hints on this slot's own locations (whoever receives the item), keyed by location id,
 * so a tile can show that something another slot asked for waits behind it. A hint for an item this
 * slot finds for itself sits in both maps.
 *
 * <p>One map for the JVM, like {@code StructureFinderState}: the server fills it here, a dedicated
 * server's clients fill their own copy from {@code HintLocationsPayload}, and in singleplayer both
 * are the same map.
 */
public final class HintLocationListener implements APEventListener {
    /** One hinted copy of an item: the slot whose world holds it, and the location there. */
    public record Spot(String player, String location) {}

    /**
     * A hinted item waiting on one of this slot's own locations: its {@code item_flags}, the AP 0.6+
     * hint {@code status} (set by the receiver; 0 when the server is older), and the item and
     * receiver already turned into names.
     */
    public record OwnHint(int flags, int status, String item, String receiver) {
        public static final int STATUS_UNSPECIFIED = 0;
        public static final int STATUS_NO_PRIORITY = 10;
        public static final int STATUS_AVOID = 20;
        public static final int STATUS_PRIORITY = 30;
        public static final int STATUS_FOUND = 40;
    }

    private static volatile Map<Long, List<Spot>> spots = Map.of();
    private static volatile Map<Long, OwnHint> ownHints = Map.of();
    /** The team and slot the maps above belong to; -1 until a list or the cache filled them. */
    private static volatile int ownerTeam = -1;
    private static volatile int ownerSlot = -1;
    private static volatile int hintsVersion;

    /** The unfound hinted copies of {@code itemId}, oldest hint first; empty when it has not been hinted. */
    public static List<Spot> spots(long itemId) {
        return spots.getOrDefault(itemId, List.of());
    }

    public static Map<Long, List<Spot>> all() {
        return spots;
    }

    /** Replaces the map wholesale — every source hands over the full list, never a diff. */
    public static void set(Map<Long, List<Spot>> value) {
        spots = Map.copyOf(value);
        hintsVersion++;
    }

    /** The unfound hints on this slot's own locations, by location id. */
    public static Map<Long, OwnHint> ownHints() {
        return ownHints;
    }

    /** Replaces the own-location hints wholesale, like {@link #set}. */
    public static void setOwnHints(Map<Long, OwnHint> value) {
        ownHints = Map.copyOf(value);
        hintsVersion++;
    }

    /** Changes whenever either map is replaced, so a reader can poll for new hints. */
    public static int hintsVersion() {
        return hintsVersion;
    }

    /** Fills both maps for the given team and slot: from the world's cache, or empty for a new slot. */
    public static void restore(int team, int slot, Map<Long, List<Spot>> cachedSpots, Map<Long, OwnHint> cachedOwn) {
        ownerTeam = team;
        ownerSlot = slot;
        set(cachedSpots);
        setOwnHints(cachedOwn);
    }

    @Override
    public void onConnected(ArchipelagoClient client, APReceivedPacket packet) {
        // A different slot's hints must not survive into this one. The same slot's (restored from the
        // cache) stay until the live list below replaces them.
        if (client.state().team() != ownerTeam || client.state().slot() != ownerSlot) {
            restore(client.state().team(), client.state().slot(), Map.of(), Map.of());
        }
        List<String> key = List.of(hintsKey(client));
        AEM.ARCHIPELAGO.gateway().getDataStorage(key);
        AEM.ARCHIPELAGO.gateway().subscribeDataStorage(key);
    }

    @Override
    public void onRetrieved(ArchipelagoClient client, APReceivedPacket packet) {
        JsonElement keys = packet.payload().get("keys");
        if (keys != null && keys.isJsonObject()) {
            apply(client, keys.getAsJsonObject().get(hintsKey(client)));
        }
    }

    @Override
    public void onSetReply(ArchipelagoClient client, APReceivedPacket packet) {
        if (hintsKey(client).equals(APJson.getString(packet.payload(), "key", ""))) {
            apply(client, packet.payload().get("value"));
        }
    }

    private static String hintsKey(ArchipelagoClient client) {
        return "_read_hints_" + client.state().team() + "_" + client.state().slot();
    }

    private static void apply(ArchipelagoClient client, JsonElement hints) {
        if (hints == null || !hints.isJsonArray()) {
            return;
        }
        int mySlot = client.state().slot();
        AEMRegistries registries = client.registries();
        Map<Long, List<Spot>> byItem = new HashMap<>();
        Map<Long, OwnHint> own = new HashMap<>();
        for (JsonElement element : hints.getAsJsonArray()) {
            if (!element.isJsonObject()) {
                continue;
            }
            JsonObject hint = element.getAsJsonObject();
            if (APJson.getBoolean(hint, "found", false)) {
                continue;
            }
            int finder = APJson.getInt(hint, "finding_player", -1);
            int receiver = APJson.getInt(hint, "receiving_player", -1);
            long locationId = APJson.getLong(hint, "location", -1L);
            long itemId = APJson.getLong(hint, "item", -1L);
            if (finder == mySlot) {
                // The receiver's game owns the item id; same lookup as the chat listener's item_id part.
                String item = registries.apGameData().itemName(receiver, itemId)
                        .orElseGet(() -> registries.apItems().name(itemId).orElse(String.valueOf(itemId)));
                String receiverName = client.state().playerName(receiver);
                own.put(locationId, new OwnHint(APJson.getInt(hint, "item_flags", 0),
                        APJson.getInt(hint, "status", OwnHint.STATUS_UNSPECIFIED), item,
                        receiverName != null ? receiverName : String.valueOf(receiver)));
            }
            if (receiver != mySlot) {
                continue;
            }
            String player = client.state().playerName(finder);
            String location = registries.apGameData().locationName(finder, locationId)
                    .orElseGet(() -> registries.apLocations().nameForId(locationId).orElse(String.valueOf(locationId)));
            byItem.computeIfAbsent(itemId, id -> new ArrayList<>())
                    .add(new Spot(player != null ? player : String.valueOf(finder), location));
        }
        // Keep each item's copies in the order they were first hinted, so a progressive item's Nth tile
        // keeps pointing at the same copy. AP stores hints as a set, so the list it sends has no stable
        // order of its own: copies already known keep their place, new ones go after them.
        byItem.replaceAll((itemId, fresh) -> {
            List<Spot> ordered = new ArrayList<>(spots(itemId));
            ordered.retainAll(fresh);
            fresh.stream().filter(spot -> !ordered.contains(spot)).forEach(ordered::add);
            return ordered;
        });
        ownerTeam = client.state().team();
        ownerSlot = mySlot;
        set(byItem);
        setOwnHints(own);
        AEMDebug.log("hints: {} unfound hinted items for this slot, {} hinted own locations",
                byItem.size(), own.size());

        MinecraftServer server = AEMServerRuntime.server();
        APSessionCache.saveHints(server);
        if (server != null) {
            server.execute(() -> server.getPlayerList().getPlayers().forEach(APStateSync::sendHints));
        }
    }
}
