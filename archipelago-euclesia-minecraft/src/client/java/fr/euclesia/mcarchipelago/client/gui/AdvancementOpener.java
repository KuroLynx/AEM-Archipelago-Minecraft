package fr.euclesia.mcarchipelago.client.gui;

import com.mojang.brigadier.arguments.StringArgumentType;
import fr.euclesia.mcarchipelago.AEM;
import fr.euclesia.mcarchipelago.client.utils.MCClient;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.advancements.AdvancementNode;
import net.minecraft.advancements.AdvancementTree;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.advancements.AdvancementsScreen;
import net.minecraft.client.multiplayer.ClientAdvancements;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

/**
 * Opens the advancement screen on one advancement: its tab selected and the view centred on its
 * tile. Driven by the client command {@code /aemclient advancement <id>}, which is what a hint
 * alert's chat line runs when clicked: a client command never reaches the server.
 *
 * <p>The tab is chosen the screen-agnostic way, through {@code ClientAdvancements.setSelectedTab}
 * once the screen has opened, which tells the screen listening to it. Not before: from 26.3 the
 * vanilla screen's init picks its first tab and writes that back into {@code ClientAdvancements},
 * over any tab chosen earlier. Centring
 * has to reach into the screen's own scroll, so it is left as a {@link #focus() request} that the
 * tab mixins ({@code AdvancementTabMixin}, and {@code AdvReloadedTabMixin} for Advancements
 * Reloaded) take on the first frame they draw the tile's tab. The tile is then outlined for a few
 * seconds ({@link #drawHighlight}).
 *
 * <p>With Advancements Reloaded loaded its screen is opened instead of vanilla's, by reflection, as
 * that mod only swaps its screen in on the advancements key.
 */
public final class AdvancementOpener {
    private static final String ADVR_MOD_ID = "advancements_reloaded";
    private static final String ADVR_SCREEN = "codes.atomys.advr.screens.AdvancementReloadedScreen";
    // A request no screen took within this long (the tile's tab was never drawn) is dropped rather
    // than applied to a later, unrelated opening.
    private static final long FOCUS_TIMEOUT_MILLIS = 5_000;
    private static final long HIGHLIGHT_MILLIS = 3_000;
    private static final long PULSE_MILLIS = 1_000;
    // The ring around a tile's 26x26 frame (5 up-left of the icon), 2 out from it and 2 thick.
    private static final int RING_FROM = -7;
    private static final int RING_TO = 23;
    private static final int RING_THICKNESS = 2;

    private static Identifier focus;
    private static long focusAt;
    private static Identifier highlight;
    private static long highlightAt;
    // Opened on the next tick rather than inside the command: the chat screen the click came from is
    // still handling it.
    private static Identifier toOpen;

    private AdvancementOpener() {}

    /** The command that opens {@code id}, for a chat line's click event. */
    public static String command(Identifier id) {
        return "/aemclient advancement " + id;
    }

    public static void register() {
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, context) -> dispatcher.register(
                ClientCommands.literal("aemclient").then(ClientCommands.literal("advancement")
                        .then(ClientCommands.argument("id", StringArgumentType.greedyString())
                                .executes(ctx -> {
                                    Identifier id = Identifier.tryParse(StringArgumentType.getString(ctx, "id"));
                                    AdvancementTree tree = MCClient.advancementTree();
                                    if (id == null || tree == null || tree.get(id) == null) {
                                        ctx.getSource().sendError(Component.translatable("message.aem.hint.open_failed"));
                                        return 0;
                                    }
                                    toOpen = id;
                                    return 1;
                                })))));
    }

    /** Once per client tick: opens the screen a command asked for. */
    public static void clientTick() {
        Identifier id = toOpen;
        toOpen = null;
        AdvancementTree tree = MCClient.advancementTree();
        AdvancementNode node = id == null || tree == null ? null : tree.get(id);
        if (node == null) {
            return;
        }
        ClientAdvancements advancements = MCClient.player().connection.getAdvancements();
        MCClient.setScreen(screen(advancements));
        advancements.setSelectedTab(node.root().holder(), true);
        focus = id;
        focusAt = System.currentTimeMillis();
    }

    private static Screen screen(ClientAdvancements advancements) {
        if (FabricLoader.getInstance().isModLoaded(ADVR_MOD_ID)) {
            try {
                return (Screen) Class.forName(ADVR_SCREEN).getConstructor(ClientAdvancements.class)
                        .newInstance(advancements);
            } catch (ReflectiveOperationException | ClassCastException e) {
                AEM.LOGGER.warn("[AEM] could not open the Advancements Reloaded screen, using vanilla's: {}", e.toString());
            }
        }
        return new AdvancementsScreen(advancements);
    }

    /** The advancement a screen should centre on, or {@code null}; the screen calls {@link #focused()} once it has. */
    public static Identifier focus() {
        if (focus != null && System.currentTimeMillis() - focusAt > FOCUS_TIMEOUT_MILLIS) {
            focus = null;
        }
        return focus;
    }

    public static void focused() {
        highlight = focus;
        highlightAt = System.currentTimeMillis();
        focus = null;
    }

    /**
     * Draws a white ring, pulsing once a second, around tile {@code id}'s frame for a few seconds
     * after the screen centred on it; given where the tile's icon was drawn.
     */
    public static void drawHighlight(GuiGraphicsExtractor graphics, Identifier id, int iconX, int iconY) {
        long age = System.currentTimeMillis() - highlightAt;
        if (!id.equals(highlight) || age > HIGHLIGHT_MILLIS) {
            return;
        }
        int alpha = (int) (0x80 + 0x7F * Math.cos(age * 2 * Math.PI / PULSE_MILLIS));
        int argb = alpha << 24 | 0xFFFFFF;
        int left = iconX + RING_FROM;
        int top = iconY + RING_FROM;
        int right = iconX + RING_TO;
        int bottom = iconY + RING_TO;
        graphics.fill(left, top, right, top + RING_THICKNESS, argb);
        graphics.fill(left, bottom - RING_THICKNESS, right, bottom, argb);
        graphics.fill(left, top + RING_THICKNESS, left + RING_THICKNESS, bottom - RING_THICKNESS, argb);
        graphics.fill(right - RING_THICKNESS, top + RING_THICKNESS, right, bottom - RING_THICKNESS, argb);
    }
}
