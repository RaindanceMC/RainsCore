package de.raindancer.core.moderation.xray;

import org.bukkit.configuration.file.YamlConfiguration;

import java.nio.file.Files;
import java.nio.file.Path;

/** Paper's own anti-xray, as its configuration files have it: there is no API that says. Reads files. */
public final class PaperAntiXray {

    private PaperAntiXray() {
    }

    /**
     * Whether Paper hides sealed ore in a world without faking any (engine mode 1). The bait ores are then the only
     * sealed ore a client ever gets, which gives every one of them away.
     */
    public static boolean exposesBaits(Path serverFolder, Path worldFolder) {
        YamlConfiguration defaults = read(serverFolder.resolve("config/paper-world-defaults.yml"));
        YamlConfiguration own = read(worldFolder.resolve("paper-world.yml"));
        boolean enabled = own.getBoolean("anticheat.anti-xray.enabled", defaults.getBoolean("anticheat.anti-xray.enabled", false));
        int mode = own.getInt("anticheat.anti-xray.engine-mode", defaults.getInt("anticheat.anti-xray.engine-mode", 1));
        return enabled && mode == 1;
    }

    private static YamlConfiguration read(Path file) {
        return Files.isRegularFile(file) ? YamlConfiguration.loadConfiguration(file.toFile()) : new YamlConfiguration();
    }
}
