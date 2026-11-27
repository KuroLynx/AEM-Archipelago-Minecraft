package fr.euclesia.mcarchipelago.server.session;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonSyntaxException;
import fr.euclesia.mcarchipelago.AEM;
import fr.euclesia.mcarchipelago.server.connect.APWorldPaths;
import fr.euclesia.mcarchipelago.server.runtime.AEMServerRuntime;
import net.minecraft.server.MinecraftServer;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Which hinted locations each player has already been alerted about ("a hinted location is now in
 * logic"), so the alert shows once per player and not again after a relog or a restart.
 *
 * <p>The client decides when to alert and acknowledges with {@code HintAlertedPayload}; this only
 * remembers. Per Minecraft player rather than per slot: everyone sharing the slot gets their own
 * alert. Persisted per world in the same way as {@link PendingChecks}, so an item that arrived while a
 * player was offline still alerts them once on their next join.
 */
public final class HintAlertStore {
    private static final String FILE_NAME = "hint_alerts.json";
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private static final Map<UUID, Set<Long>> ALERTED = new HashMap<>();

    /** The on-disk shape: player uuid to the location ids already alerted. */
    private static final class Stored {
        Map<UUID, List<Long>> alerted = new HashMap<>();
    }

    private HintAlertStore() {}

    /** Loads the store for a world. Called at server start, before anyone can join. */
    public static synchronized void load(Path worldRoot) {
        ALERTED.clear();
        Path file = APWorldPaths.readPath(worldRoot, FILE_NAME);
        if (!Files.exists(file)) {
            return;
        }
        try {
            Stored stored = GSON.fromJson(Files.readString(file), Stored.class);
            if (stored != null && stored.alerted != null) {
                stored.alerted.forEach((player, ids) -> {
                    if (player != null && ids != null) {
                        ALERTED.put(player, new LinkedHashSet<>(ids));
                    }
                });
            }
        } catch (IOException | JsonSyntaxException exception) {
            AEM.LOGGER.warn("Could not read the hint alert history: {}", exception.toString());
        }
    }

    /** The location ids this player has already been alerted about. */
    public static synchronized List<Long> alerted(UUID player) {
        return List.copyOf(ALERTED.getOrDefault(player, Set.of()));
    }

    /** Records alerts a player has been shown, and writes the store out when anything is new. */
    public static synchronized void add(UUID player, Collection<Long> locations) {
        Set<Long> ids = ALERTED.computeIfAbsent(player, uuid -> new LinkedHashSet<>());
        boolean changed = false;
        for (Long id : locations) {
            if (id != null) {
                changed |= ids.add(id);
            }
        }
        if (changed) {
            save();
        }
    }

    private static void save() {
        MinecraftServer server = AEMServerRuntime.server();
        if (server == null) {
            return;
        }
        try {
            Stored stored = new Stored();
            ALERTED.forEach((player, ids) -> stored.alerted.put(player, new ArrayList<>(ids)));
            Files.writeString(APWorldPaths.writePath(server, FILE_NAME), GSON.toJson(stored));
        } catch (IOException exception) {
            AEM.LOGGER.warn("Could not save the hint alert history: {}", exception.toString());
        }
    }
}
