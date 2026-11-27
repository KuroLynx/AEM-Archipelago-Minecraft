package fr.euclesia.mcarchipelago.client.hint;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonSyntaxException;
import fr.euclesia.mcarchipelago.AEM;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * This client's own settings, persisted to {@code config/aem-client.json}: which hinted locations
 * alert when they come into logic ({@link HintAlertRules.Mode}). Per player, not per world or room,
 * so it is a client file rather than anything the server keeps. Same pattern as
 * {@code APConnectConfig}.
 */
public final class HintAlertConfig {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("aem-client.json");

    private static HintAlertConfig instance;

    public HintAlertRules.Mode alerts = HintAlertRules.Mode.PROGRESSION_USEFUL;

    public static HintAlertConfig get() {
        if (instance == null) {
            instance = load();
        }
        return instance;
    }

    private static HintAlertConfig load() {
        if (Files.exists(FILE)) {
            try {
                HintAlertConfig loaded = GSON.fromJson(Files.readString(FILE), HintAlertConfig.class);
                if (loaded != null) {
                    if (loaded.alerts == null) { // an unknown mode name reads as null
                        loaded.alerts = HintAlertRules.Mode.PROGRESSION_USEFUL;
                    }
                    return loaded;
                }
            } catch (IOException | JsonSyntaxException exception) {
                AEM.LOGGER.warn("Failed to read AEM client config, using defaults", exception);
            }
        }
        return new HintAlertConfig();
    }

    public void save() {
        try {
            Files.createDirectories(FILE.getParent());
            Files.writeString(FILE, GSON.toJson(this));
        } catch (IOException exception) {
            AEM.LOGGER.warn("Failed to save AEM client config", exception);
        }
    }
}
