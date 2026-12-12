package de.raindancer.core.platform.client;

import de.raindancer.core.platform.util.Scheduling;
import org.bukkit.Bukkit;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.plugin.Plugin;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Entities only Bedrock players see: stand-ins for things Geyser cannot draw, like display entities. Java players
 * never get them sent. Core listens for joins; whoever makes such an entity calls {@link #show} and, before removing
 * it, {@link #forget}.
 */
public final class BedrockOnly implements Listener {

    private record Shown(Plugin plugin, Entity entity) {
    }

    private static final Map<UUID, Shown> SHOWN = new ConcurrentHashMap<>();

    /** Hidden from everyone from now on except Bedrock players, those online now and those joining later. */
    public static void show(Plugin plugin, Entity entity) {
        entity.setVisibleByDefault(false);
        SHOWN.put(entity.getUniqueId(), new Shown(plugin, entity));
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (Bedrock.is(player)) {
                Scheduling.entity(plugin, player, () -> player.showEntity(plugin, entity));
            }
        }
    }

    /** Lets go of it: each Bedrock player's record that it may see it is dropped, which a removed entity leaves. */
    public static void forget(Entity entity) {
        Shown shown = SHOWN.remove(entity.getUniqueId());
        if (shown == null || !shown.plugin().isEnabled()) {
            return;
        }
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (Bedrock.is(player)) {
                Scheduling.entity(shown.plugin(), player, () -> player.hideEntity(shown.plugin(), entity));
            }
        }
    }

    /** How many are shown, for tests and diagnosis. */
    public static int count() {
        return SHOWN.size();
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        if (!Bedrock.is(player)) {
            return;
        }
        // a figure in an unloaded chunk was removed with it, without anyone calling forget
        SHOWN.values().removeIf(shown -> !shown.entity().isValid() || !shown.plugin().isEnabled());
        SHOWN.values().forEach(shown -> player.showEntity(shown.plugin(), shown.entity()));
    }
}
