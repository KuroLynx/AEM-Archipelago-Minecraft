package fr.euclesia.mcarchipelago.client.compat.advancementsreloaded;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * A tile's place in its Advancements Reloaded tab, for {@link AdvReloadedTabMixin} to centre on.
 * That mod's widget class is not on the compile classpath, so the tab mixin holds its widgets as
 * plain objects and reads them through this.
 */
@Mixin(targets = "codes.atomys.advr.screens.AdvancementReloadedWidget")
public interface AdvReloadedWidgetAccessor {
    @Accessor("x")
    int archipelago_euclesia$x();

    @Accessor("y")
    int archipelago_euclesia$y();
}
