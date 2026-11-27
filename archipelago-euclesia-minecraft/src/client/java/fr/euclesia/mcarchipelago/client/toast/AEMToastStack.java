package fr.euclesia.mcarchipelago.client.toast;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/**
 * The timing of the AEM toast stack, with no Minecraft in it, so it can be checked on its own
 * ({@link AEMToastHud} draws it and plays the sound).
 *
 * <p>Newest on top: an entering toast takes the top slot and pushes the others down one. At most
 * {@link #MAX_VISIBLE} show; one more pushes the bottom (oldest) out. Entering is rate-limited to one
 * per {@link #ENTER_GAP_MS}, so a burst (a reconnect can bring twenty alerts at once) plays as a
 * visible sequence instead of landing in one frame; the rest wait in order and none is lost. Once
 * {@link #IDLE_MS} pass with nothing entering, toasts leave one at a time from the bottom, one per
 * {@link #STEP_MS}; a new arrival stops that and starts the idle wait again.
 *
 * <p>Time is passed in, never read, so the same calls run the game and the check. Render thread only.
 */
public final class AEMToastStack<T> {
    public static final int MAX_VISIBLE = 5;
    public static final long IDLE_MS = 10000;
    public static final long STEP_MS = 1000;
    public static final long ENTER_GAP_MS = 400;
    /** How long entering and leaving slide for; also how long a leaving toast stays drawable. */
    public static final long SLIDE_MS = 250;

    /** A toast on screen: when it entered, and once it leaves, when and from which slot. */
    public static final class Entry<T> {
        public final T item;
        public final long enteredAt;
        private long leftAt;
        private int leftSlot;

        Entry(T item, long enteredAt) {
            this.item = item;
            this.enteredAt = enteredAt;
        }

        public long leftAt() {
            return leftAt;
        }

        public int leftSlot() {
            return leftSlot;
        }
    }

    private final Deque<T> pending = new ArrayDeque<>();
    private final List<Entry<T>> visible = new ArrayList<>(); // index 0 = top slot, newest
    private final List<Entry<T>> leaving = new ArrayList<>();
    // Far enough in the past that the first toast enters at once and nothing counts as idle-expired.
    private long lastEnterAt = Long.MIN_VALUE / 2;
    private long lastLeaveAt = Long.MIN_VALUE / 2;

    /** Queues a toast; it enters on a later {@link #update}, in order. */
    public void push(T item) {
        pending.add(item);
    }

    /**
     * Advances the stack to {@code now}: at most one toast enters or leaves per call.
     *
     * @return the toast that entered (for its sound), or {@code null}
     */
    public T update(long now) {
        leaving.removeIf(entry -> now - entry.leftAt >= SLIDE_MS);
        if (!pending.isEmpty()) {
            if (now - lastEnterAt < ENTER_GAP_MS) {
                return null;
            }
            Entry<T> entry = new Entry<>(pending.poll(), now);
            visible.addFirst(entry);
            lastEnterAt = now;
            if (visible.size() > MAX_VISIBLE) {
                leaveBottom(now);
            }
            return entry.item;
        }
        if (!visible.isEmpty() && now - lastEnterAt >= IDLE_MS && now - lastLeaveAt >= STEP_MS) {
            leaveBottom(now);
        }
        return null;
    }

    private void leaveBottom(long now) {
        Entry<T> entry = visible.removeLast();
        entry.leftAt = now;
        entry.leftSlot = visible.size();
        leaving.add(entry);
        lastLeaveAt = now;
    }

    /** The toasts in their slots, top (newest) first. */
    public List<Entry<T>> visible() {
        return visible;
    }

    /** Toasts still sliding out. */
    public List<Entry<T>> leaving() {
        return leaving;
    }

    /** Toasts waiting to enter. */
    public int pendingCount() {
        return pending.size();
    }

    /** How far a slide that started at {@code since} (an entry or a leave) has got by {@code now}, 0 to 1. */
    public static float slide(long since, long now) {
        return Math.clamp((now - since) / (float) SLIDE_MS, 0.0F, 1.0F);
    }

    public void clear() {
        pending.clear();
        visible.clear();
        leaving.clear();
        lastEnterAt = Long.MIN_VALUE / 2;
        lastLeaveAt = Long.MIN_VALUE / 2;
    }
}
