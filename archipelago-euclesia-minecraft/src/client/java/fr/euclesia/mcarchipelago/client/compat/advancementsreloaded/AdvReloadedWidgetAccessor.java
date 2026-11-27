package fr.euclesia.mcarchipelago.client.compat.advancementsreloaded;

import net.minecraft.advancements.AdvancementNode;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * A tile's place in its Advancements Reloaded tab, for {@link AdvReloadedTabMixin} to centre on and
 * to lay out as a tracker grid. That mod's widget class is not on the compile classpath, so the tab
 * mixin holds its widgets as plain objects and reads them through this.
 */
@Mixin(targets = "codes.atomys.advr.screens.AdvancementReloadedWidget")
public interface AdvReloadedWidgetAccessor {
    @Accessor("x")
    int archipelago_euclesia$x();

    @Accessor("y")
    int archipelago_euclesia$y();

    @Accessor("x")
    @Mutable
    void archipelago_euclesia$setX(int x);

    @Accessor("y")
    @Mutable
    void archipelago_euclesia$setY(int y);

    @Accessor("advancement")
    AdvancementNode archipelago_euclesia$advancement();
}
