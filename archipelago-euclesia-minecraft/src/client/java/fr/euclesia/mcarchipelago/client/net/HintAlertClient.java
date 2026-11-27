package fr.euclesia.mcarchipelago.client.net;

import java.util.Collection;
import java.util.HashSet;
import java.util.Set;

/**
 * The hinted locations this player has been alerted about this session, added to as alerts are
 * shown and forgotten on disconnect, so every join alerts again.
 */
public final class HintAlertClient {
    private static final Set<Long> ALERTED = new HashSet<>();
    // False from disconnect until the server's hints arrive: in singleplayer the hints are restored from
    // the world cache before that, and may be stale.
    private static boolean ready;

    private HintAlertClient() {}

    /** Whether the server's hints have arrived since the last disconnect; nothing alerts before. */
    public static synchronized boolean ready() {
        return ready;
    }

    /** Whether this location has already alerted. */
    public static synchronized boolean isAlerted(long locationId) {
        return ALERTED.contains(locationId);
    }

    /** Records alerts just shown, so they do not alert again this session. */
    public static synchronized void markAlerted(Collection<Long> locationIds) {
        ALERTED.addAll(locationIds);
    }

    /** The server's hints have arrived; alerts may run. */
    static synchronized void hintsArrived() {
        ready = true;
    }

    /** Forgets the set on disconnect; alerts wait for the next server hints. */
    static synchronized void reset() {
        ALERTED.clear();
        ready = false;
    }
}
