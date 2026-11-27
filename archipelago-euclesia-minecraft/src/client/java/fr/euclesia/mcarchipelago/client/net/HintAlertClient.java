package fr.euclesia.mcarchipelago.client.net;

import fr.euclesia.mcarchipelago.net.HintAlertedPayload;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;

import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * The hinted locations this player has already been alerted about. Filled from
 * {@code HintLocationsPayload} (the server's per-player store), added to as alerts are shown, and
 * each addition acknowledged with {@link HintAlertedPayload} so it survives a relog.
 */
public final class HintAlertClient {
    private static final Set<Long> ALERTED = new HashSet<>();
    // False from disconnect until the server's set arrives: in singleplayer the hints are restored from
    // the world cache before that, and alerting in between would repeat every alert already shown.
    private static boolean ready;

    private HintAlertClient() {}

    /** Whether the server's alerted set has arrived since the last disconnect; nothing alerts before. */
    public static synchronized boolean ready() {
        return ready;
    }

    /** Whether this location has already alerted. */
    public static synchronized boolean isAlerted(long locationId) {
        return ALERTED.contains(locationId);
    }

    /** Records alerts just shown and tells the server, so they do not alert again. */
    public static void markAlerted(Collection<Long> locationIds) {
        synchronized (HintAlertClient.class) {
            ALERTED.addAll(locationIds);
        }
        if (ClientPlayNetworking.canSend(HintAlertedPayload.TYPE)) {
            ClientPlayNetworking.send(new HintAlertedPayload(List.copyOf(locationIds)));
        }
    }

    /** Replaces the set with the server's copy, which already holds everything acknowledged. */
    static synchronized void set(Collection<Long> locationIds) {
        ALERTED.clear();
        ALERTED.addAll(locationIds);
        ready = true;
    }

    /** Forgets the set on disconnect; alerts wait for the next server copy. */
    static synchronized void reset() {
        ALERTED.clear();
        ready = false;
    }
}
