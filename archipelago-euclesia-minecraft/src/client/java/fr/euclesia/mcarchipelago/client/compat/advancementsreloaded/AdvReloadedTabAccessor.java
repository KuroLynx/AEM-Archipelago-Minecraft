package fr.euclesia.mcarchipelago.client.compat.advancementsreloaded;

import net.minecraft.advancements.AdvancementNode;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** A tab's root, for {@link AdvReloadedScreenMixin} to sort by (that mod's tab class is not on the compile classpath). */
@Mixin(targets = "codes.atomys.advr.screens.AdvancementReloadedTab")
public interface AdvReloadedTabAccessor {
    @Accessor("root")
    AdvancementNode archipelago_euclesia$root();
}
