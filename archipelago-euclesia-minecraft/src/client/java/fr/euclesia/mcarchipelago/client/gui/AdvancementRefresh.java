package fr.euclesia.mcarchipelago.client.gui;

import fr.euclesia.mcarchipelago.client.utils.MCClient;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.ClientAdvancements;
import net.minecraft.resources.Identifier;

/**
 * Rebuilds the open advancement screen's tiles in place, so they read their descriptions again: a
 * tile reads its description once, when it is built. Used when new hints arrive.
 *
 * <p>Works for any screen that listens to {@code ClientAdvancements} (vanilla's and the compat mods'):
 * the screen is handed the whole tree again, as its own init does, but init itself does not run, so
 * its buttons, search box and selected tab stay. The rebuilt tabs start unscrolled, so the shown
 * tab's view is carried over: the tab mixins report it on every draw ({@link #drawn}) and the
 * replacement takes it back on its first draw ({@link #take}).
 */
public final class AdvancementRefresh {
    private static Identifier root;  // the tab drawn last, and its view
    private static double x;
    private static double y;
    private static boolean carry;    // a refresh ran: the next tab drawn gets the view back, if it is root's

    private AdvancementRefresh() {}

    public static void refresh() {
        Screen screen = MCClient.screen();
        Minecraft minecraft = Minecraft.getInstance();
        if (!(screen instanceof ClientAdvancements.Listener listener) || minecraft.getConnection() == null) {
            return;
        }
        //? if <26.3 {
        listener.onAdvancementsCleared();  // 26.3 rebuilds every tab on its own in onAdvancementsUpdated
        //?}
        carry = root != null;
        minecraft.getConnection().getAdvancements().setListener(listener);
    }

    /** From a tab's draw, before it scrolls: the view to put back, or {@code null}. */
    public static double[] take(Identifier tabRoot) {
        if (!carry) {
            return null;
        }
        carry = false;
        return tabRoot.equals(root) ? new double[] {x, y} : null;
    }

    /** From a tab's draw: the view it draws with. */
    public static void drawn(Identifier tabRoot, double scrollX, double scrollY) {
        root = tabRoot;
        x = scrollX;
        y = scrollY;
    }
}
