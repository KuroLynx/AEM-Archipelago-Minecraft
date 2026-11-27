package fr.euclesia.mcarchipelago.client.hint;

import fr.euclesia.mcarchipelago.client.logic.LogicState;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.LongFunction;
import java.util.function.LongPredicate;
import java.util.function.ToIntFunction;

/**
 * Which hinted locations of ours are due an alert, as a pure decision with no game state of its own,
 * so it can be checked without Minecraft ({@link HintAlerts} feeds it the live registries).
 *
 * <p>A location alerts once, when all of these hold: the player's {@link Mode} lets its hint through,
 * it is not checked, its logic state is {@link LogicState#IN_LOGIC} (glitchable, unknown and the rest
 * wait), and it has not alerted before. Nothing alerts until the alerted set is {@code ready}: that
 * set comes from the server, and alerting before it arrives would repeat every alert already shown.
 *
 * <p>The receiver's AP hint status overrides the classification: priority always alerts (unless the
 * mode is {@link Mode#OFF}), avoid and no-priority never do, unspecified follows the mode.
 */
public final class HintAlertRules {
    /** Which hints alert, by the hinted item's classification. Stored in the client config by name. */
    public enum Mode {
        PROGRESSION_USEFUL, PROGRESSION, ALL, OFF;

        /** The next mode in the options-screen cycle. */
        public Mode next() {
            return values()[(ordinal() + 1) % values().length];
        }
    }

    // AP 0.6+ hint status, the same values as HintLocationListener.OwnHint (which this class cannot
    // import and stay buildable on its own).
    static final int STATUS_NO_PRIORITY = 10;
    static final int STATUS_AVOID = 20;
    static final int STATUS_PRIORITY = 30;

    // AP item_flags bits.
    private static final int FLAG_PROGRESSION = 1;
    private static final int FLAG_USEFUL = 2;

    private HintAlertRules() {}

    /** Whether a hint with these {@code item_flags} and status gets through {@code mode}. */
    public static boolean passes(Mode mode, int flags, int status) {
        if (mode == Mode.OFF) {
            return false;
        }
        return switch (status) {
            case STATUS_PRIORITY -> true;
            case STATUS_AVOID, STATUS_NO_PRIORITY -> false;
            default -> switch (mode) {
                case PROGRESSION_USEFUL -> (flags & (FLAG_PROGRESSION | FLAG_USEFUL)) != 0;
                case PROGRESSION -> (flags & FLAG_PROGRESSION) != 0;
                case ALL, OFF -> true; // OFF returned above
            };
        };
    }

    /**
     * The location ids that alert now, in ascending order.
     *
     * @param hints    the hints on our own locations, by location id
     * @param flags    a hint's {@code item_flags}
     * @param status   a hint's AP status
     * @param checked  whether a location is checked
     * @param state    a location's logic state ({@link LogicState#UNKNOWN} when it cannot be told)
     * @param alerted  whether a location has alerted before
     */
    public static <H> List<Long> due(Mode mode, boolean ready, Map<Long, H> hints, ToIntFunction<H> flags,
                                     ToIntFunction<H> status, LongPredicate checked,
                                     LongFunction<LogicState> state, LongPredicate alerted) {
        List<Long> due = new ArrayList<>();
        if (!ready || mode == Mode.OFF) {
            return due;
        }
        hints.forEach((locationId, hint) -> {
            if (passes(mode, flags.applyAsInt(hint), status.applyAsInt(hint))
                    && !checked.test(locationId)
                    && state.apply(locationId) == LogicState.IN_LOGIC
                    && !alerted.test(locationId)) {
                due.add(locationId);
            }
        });
        due.sort(null);
        return due;
    }
}
