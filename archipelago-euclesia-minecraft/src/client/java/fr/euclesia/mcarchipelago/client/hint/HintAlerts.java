package fr.euclesia.mcarchipelago.client.hint;

import fr.euclesia.mcarchipelago.AEM;
import fr.euclesia.mcarchipelago.archipelago.ArchipelagoClient;
import fr.euclesia.mcarchipelago.client.gui.AdvancementOpener;
import fr.euclesia.mcarchipelago.client.logic.LogicColors;
import fr.euclesia.mcarchipelago.client.logic.LogicProviders;
import fr.euclesia.mcarchipelago.client.logic.LogicState;
import fr.euclesia.mcarchipelago.client.logic.StubLogicProvider;
import fr.euclesia.mcarchipelago.client.net.HintAlertClient;
import fr.euclesia.mcarchipelago.client.toast.AEMToastHud;
import fr.euclesia.mcarchipelago.client.toast.HintToast;
import fr.euclesia.mcarchipelago.registry.APLocationRegistry;
import fr.euclesia.mcarchipelago.server.ap.ArchipelagoChatListener;
import fr.euclesia.mcarchipelago.server.ap.HintLocationListener;
import net.minecraft.ChatFormatting;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.advancements.DisplayInfo;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Tells the player when a hinted location of theirs comes into logic: a toast with the toast sound
 * ({@link AEMToastHud}) and a chat line that opens the advancement screen on that tile when clicked.
 * Each location's toast shows once per player, across relogs: shown ids go to {@link HintAlertClient},
 * which tells the server to keep them. Its chat line shows once per session, so every join lists
 * again what is due, toast or not.
 *
 * <p>Polled from the client tick, and only re-run when something that can change the answer did:
 * an item arrived ({@code receivedVersion}), a check was made ({@code checkedVersion}), the hint list
 * was replaced ({@code hintsVersion}), the alerted set arrived, or the setting changed. Which
 * locations are due is {@link HintAlertRules#due}; this class only feeds it and shows the result.
 */
public final class HintAlerts {
    /** What AP location names start with, dropped when a toast falls back to one. */
    private static final String LOCATION_PREFIX = "Advancement: ";

    private static int receivedVersion = -1;
    private static int checkedVersion = -1;
    private static int hintsVersion = -1;
    private static boolean ready;
    private static HintAlertRules.Mode mode;
    /** Locations whose chat line showed this session; forgotten on {@link #reset}. */
    private static final Set<Long> CHAT_SHOWN = new HashSet<>();

    private HintAlerts() {}

    /** Forgets what the last pass saw, so the next world is evaluated from scratch. */
    public static void reset() {
        receivedVersion = -1;
        checkedVersion = -1;
        hintsVersion = -1;
        ready = false;
        mode = null;
        CHAT_SHOWN.clear();
    }

    /** Once per client tick. */
    public static void clientTick(Minecraft client) {
        if (client.player == null || client.level == null || LogicProviders.get() instanceof StubLogicProvider) {
            return;
        }
        ArchipelagoClient ap = AEM.ARCHIPELAGO.client();
        APLocationRegistry locations = ap.registries().apLocations();
        int received = ap.registries().apItems().receivedVersion();
        int checked = locations.checkedVersion();
        int hints = HintLocationListener.hintsVersion();
        boolean nowReady = HintAlertClient.ready();
        HintAlertRules.Mode nowMode = HintAlertConfig.get().alerts;
        if (received == receivedVersion && checked == checkedVersion && hints == hintsVersion
                && nowReady == ready && nowMode == mode) {
            return;
        }
        receivedVersion = received;
        checkedVersion = checked;
        hintsVersion = hints;
        ready = nowReady;
        mode = nowMode;

        Map<Long, HintLocationListener.OwnHint> own = HintLocationListener.ownHints();
        List<Long> due = HintAlertRules.due(nowMode, nowReady, own,
                HintLocationListener.OwnHint::flags, HintLocationListener.OwnHint::status,
                locations::isChecked,
                locationId -> advancementFor(locationId).map(LogicProviders::stateFor).orElse(LogicState.UNKNOWN),
                CHAT_SHOWN::contains);
        if (due.isEmpty()) {
            return;
        }
        List<Long> shown = new ArrayList<>();
        for (long locationId : due) {
            Identifier advancement = advancementFor(locationId).orElseThrow();
            // Not in the client's advancement data yet (just after joining, the hints come first):
            // wait for it, so the alert has the tile's own title and icon.
            if (client.player.connection.getAdvancements().get(advancement) == null) {
                continue;
            }
            boolean toast = !HintAlertClient.isAlerted(locationId);
            alert(client, locationId, advancement, own.get(locationId), toast);
            CHAT_SHOWN.add(locationId);
            if (toast) {
                shown.add(locationId);
            }
        }
        if (due.stream().anyMatch(id -> !CHAT_SHOWN.contains(id))) {
            // ponytail: re-polls every tick while a tile is missing; hook advancement updates if that ever costs
            receivedVersion = -1;
        }
        if (!shown.isEmpty()) {
            HintAlertClient.markAlerted(shown);
        }
    }

    /**
     * The tile a location is shown on: its advancement, or the tracker tile carrying it (kill and boss
     * checks), or empty for a location with neither.
     */
    public static Optional<Identifier> advancementFor(long locationId) {
        ArchipelagoClient ap = AEM.ARCHIPELAGO.client();
        Optional<String> gameId = ap.registries().apLocations().gameIdForId(locationId);
        if (gameId.isEmpty()) {
            String[] tracker = new String[1];
            ap.registries().apTrackers().forEach((id, linkage) -> {
                if (linkage.locationId() != null && linkage.locationId() == locationId) {
                    tracker[0] = id;
                }
            });
            gameId = Optional.ofNullable(tracker[0]);
        }
        return gameId.map(Identifier::tryParse);
    }

    private static void alert(Minecraft client, long locationId, Identifier advancement,
                              HintLocationListener.OwnHint hint, boolean toast) {
        ChatFormatting color = ArchipelagoChatListener.itemColor(hint.flags());
        AdvancementHolder holder = client.player.connection.getAdvancements().get(advancement);
        DisplayInfo display = holder == null ? null : holder.value().display().orElse(null);
        Component title = display != null ? title(display)
                : Component.literal(AEM.ARCHIPELAGO.client().registries().apLocations().nameForId(locationId)
                        .map(name -> name.startsWith(LOCATION_PREFIX) ? name.substring(LOCATION_PREFIX.length()) : name)
                        .orElse(advancement.toString()));
        ItemStack icon = display != null ? icon(display) : new ItemStack(Items.PAPER);

        Component item = Component.literal(hint.item()).withStyle(color);
        if (toast) {
            AEMToastHud.push(new HintToast(advancement, icon, LogicColors.rgb(color), title));
        }
        client.player.sendSystemMessage(Component.translatable("message.aem.hint.available",
                        title, item, hint.receiver())
                .withStyle(style -> style.withClickEvent(new ClickEvent.RunCommand(AdvancementOpener.command(advancement)))));
    }

    // 26.3 made DisplayInfo a record: getTitle()/getIcon() became title()/icon().
    private static Component title(DisplayInfo display) {
        //? if >=26.3 {
        /*return display.title();
        *///?} else {
        return display.getTitle();
        //?}
    }

    private static ItemStack icon(DisplayInfo display) {
        //? if >=26.3 {
        /*return display.icon().create();
        *///?} else {
        return display.getIcon().create();
        //?}
    }
}
