package fr.euclesia.mcarchipelago.client.toast;

import fr.euclesia.mcarchipelago.client.mixin.ToastManagerAccessor;
import fr.euclesia.mcarchipelago.client.utils.MCClient;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElement;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.toasts.Toast;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.sounds.SoundEvents;

/**
 * Draws the AEM toast stack ({@link AEMToastStack}) in the top-right corner, as a HUD element of our
 * own rather than through vanilla's {@code ToastManager}: vanilla fills free slots and times each toast
 * out on its own, but it neither pushes older toasts down nor drains them one by one, which is what a
 * burst of alerts after a reconnect needs to stay readable.
 *
 * <p>Vanilla's own toasts keep their corner: the stack starts below the rows they occupy (read
 * through {@link ToastManagerAccessor}) and slides back up as they leave. Like vanilla's toasts it
 * shows over an open screen (drawn after it, from the screen hook) and hides with the HUD (F1). The
 * timing runs from the client tick, so a hidden or paused stack still drains.
 */
public final class AEMToastHud implements HudElement {
    private static final AEMToastStack<HintToast> STACK = new AEMToastStack<>();

    // The stack's current top, easing towards the bottom of vanilla's toasts, and the last frame time
    // it eased at.
    private static float top;
    private static long lastFrameAt;

    /** Queues a toast; it enters in turn, with the toast sound. */
    public static void push(HintToast toast) {
        STACK.push(toast);
    }

    /** Drops every toast, shown or waiting; on leaving a world. */
    public static void clear() {
        STACK.clear();
    }

    /** Once per client tick: lets the next toast in, or the bottom one out. */
    public static void tick() {
        if (STACK.update(System.currentTimeMillis()) != null) {
            MCClient.mc().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_TOAST_IN, 1.0F, 1.0F));
        }
    }

    /** The HUD path, for when no screen is open; with one open, {@link #drawOverScreen} draws instead. */
    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker) {
        if (MCClient.screen() == null) {
            drawStack(graphics, false);
        }
    }

    /**
     * The screen path: called after an open screen has drawn, so the stack sits above it the way
     * vanilla's toasts do, rather than under it where it would drain away unseen.
     */
    public static void drawOverScreen(GuiGraphicsExtractor graphics) {
        drawStack(graphics, true);
    }

    // One path per frame draws, so the easing below also runs once per frame. Hidden with the HUD on
    // both paths, as vanilla's ToastManager does (it returns early on hideGui / Hud.isHidden()).
    private static void drawStack(GuiGraphicsExtractor graphics, boolean newStratum) {
        long now = System.currentTimeMillis();
        float target = ((ToastManagerAccessor) MCClient.toastManager()).archipelago_euclesia$occupiedSlots().length()
                * (float) Toast.SLOT_HEIGHT;
        // One slot per slide time, the pace the toasts themselves move at.
        float step = Math.max(0L, now - lastFrameAt) * Toast.SLOT_HEIGHT / (float) AEMToastStack.SLIDE_MS;
        top += Math.clamp(target - top, -step, step);
        lastFrameAt = now;

        if (MCClient.hudHidden() || (STACK.visible().isEmpty() && STACK.leaving().isEmpty())) {
            return;
        }
        if (newStratum) {
            graphics.nextStratum(); // above everything the screen drew, its items and text included
        }
        int left = graphics.guiWidth() - HintToast.WIDTH;
        // The newest slides in from the right while the rest move down one slot to make room.
        float entered = STACK.visible().isEmpty() ? 1.0F
                : AEMToastStack.slide(STACK.visible().getFirst().enteredAt, now);
        for (int i = 0; i < STACK.visible().size(); i++) {
            float slot = i == 0 ? 0.0F : i - 1 + entered;
            float x = i == 0 ? (1.0F - entered) * HintToast.WIDTH : 0.0F;
            draw(graphics, STACK.visible().get(i).item, left + x, top + slot * HintToast.HEIGHT);
        }
        for (AEMToastStack.Entry<HintToast> entry : STACK.leaving()) {
            float out = AEMToastStack.slide(entry.leftAt(), now);
            // Pushed off the bottom by a new toast: it keeps moving down with the others as it goes.
            float slot = entry.leftSlot() == AEMToastStack.MAX_VISIBLE ? entry.leftSlot() - 1 + out : entry.leftSlot();
            draw(graphics, entry.item, left + out * HintToast.WIDTH, top + slot * HintToast.HEIGHT);
        }
    }

    private static void draw(GuiGraphicsExtractor graphics, HintToast toast, float x, float y) {
        graphics.pose().pushMatrix();
        graphics.pose().translate(x, y);
        toast.draw(graphics, MCClient.mc().font);
        graphics.pose().popMatrix();
    }
}
