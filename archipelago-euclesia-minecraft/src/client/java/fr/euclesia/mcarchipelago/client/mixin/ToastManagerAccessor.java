package fr.euclesia.mcarchipelago.client.mixin;

import net.minecraft.client.gui.components.toasts.ToastManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.BitSet;

/**
 * Which of vanilla's toast slots are taken, so the AEM toast stack ({@code AEMToastHud}) can start
 * below vanilla's visible toasts instead of drawing over them. Each set bit is one
 * {@code Toast.SLOT_HEIGHT} row from the top.
 */
@Mixin(ToastManager.class)
public interface ToastManagerAccessor {
    @Accessor("occupiedSlots")
    BitSet archipelago_euclesia$occupiedSlots();
}
