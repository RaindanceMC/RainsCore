package de.raindancer.core.content.actions;

import de.raindancer.core.platform.log.LogChannel;
import de.raindancer.core.platform.util.Scheduling;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Bukkit;
import org.bukkit.Keyed;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.SoundCategory;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;
import org.bukkit.potion.PotionEffect;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Carries out {@link PlayerAction}s on a player, on the thread that owns them. Timed attributes are transient
 * modifiers: never written to the player's file, so a crash or a quit cannot leave anybody tiny for good. The same
 * attribute or command chain again restarts its time rather than stacking. Call {@link #finishAll()} when stopping.
 */
public final class ActionRunner {

    private static final MiniMessage MINI = MiniMessage.miniMessage();

    private final Plugin plugin;
    private final LogChannel log;
    private final Random random = new Random();
    private final Map<String, Long> generations = new ConcurrentHashMap<>();
    private final AtomicLong counter = new AtomicLong();
    private final Map<String, List<String>> pendingUndo = new ConcurrentHashMap<>();

    public ActionRunner(Plugin plugin, LogChannel log) {
        this.plugin = plugin;
        this.log = log;
    }

    /** Completes with false when the player left before anything could be done. */
    public CompletableFuture<Boolean> run(Player player, List<PlayerAction> actions, Map<String, String> values) {
        CompletableFuture<Boolean> done = new CompletableFuture<>();
        Scheduling.entity(plugin, player, () -> {
            if (!player.isOnline()) {
                done.complete(false);
                return;
            }
            for (PlayerAction action : actions) {
                try {
                    apply(player, action, values);
                } catch (RuntimeException failed) {
                    log.warn(failed, "Action {} failed on {}", action, player.getName());
                }
            }
            done.complete(true);
        }, () -> done.complete(false));
        return done;
    }

    private void apply(Player player, PlayerAction action, Map<String, String> values) {
        switch (action) {
            case PlayerAction.Attribute a -> attribute(player, a);
            case PlayerAction.Potion p -> {
                var type = lookup(Registry.EFFECT, p.effect(), "potion effect");
                if (type != null) {
                    player.addPotionEffect(new PotionEffect(type, p.seconds() * 20, p.amplifier()));
                }
            }
            case PlayerAction.Sound s -> {
                var sound = lookup(Registry.SOUNDS, s.sound(), "sound");
                if (sound != null) {
                    var at = player.getLocation();
                    at.subtract(at.getDirection().setY(0).normalize().multiply(s.behind()));
                    player.playSound(at, sound, SoundCategory.HOSTILE, s.volume(), s.pitch());
                }
            }
            case PlayerAction.ShuffleInventory ignored -> {
                var inventory = player.getInventory();
                List<ItemStack> mixed = PlayerActions.shuffled(Arrays.asList(inventory.getStorageContents()), random);
                inventory.setStorageContents(mixed.toArray(ItemStack[]::new));
            }
            case PlayerAction.Message m -> player.sendMessage(text(m.text(), values));
            case PlayerAction.ActionBar b -> player.sendActionBar(text(b.text(), values));
            case PlayerAction.Title t -> player.showTitle(net.kyori.adventure.title.Title.title(text(t.title(), values),
                    t.subtitle().isEmpty() ? Component.empty() : text(t.subtitle(), values)));
            case PlayerAction.Command c -> command(player, c, values);
        }
    }

    private void command(Player player, PlayerAction.Command c, Map<String, String> values) {
        List<String> run = c.commands().stream().map(line -> PlayerActions.fillCommand(line, values)).toList();
        Scheduling.global(plugin, () -> dispatch(run));
        if (c.undo().isEmpty()) {
            return;
        }
        List<String> undo = c.undo().stream().map(line -> PlayerActions.fillCommand(line, values)).toList();
        // the same chain again restarts its time: the first undo must not end the second run early
        String slot = player.getUniqueId() + "/" + c.hashCode();
        long generation = counter.incrementAndGet();
        generations.put(slot, generation);
        pendingUndo.put(slot, undo);
        Scheduling.globalLater(plugin, c.seconds() * 20L, () -> {
            if (generations.remove(slot, generation)) {
                pendingUndo.remove(slot);
                dispatch(undo);
            }
        });
    }

    /**
     * Runs every undo that is still waiting, at once. For when the plugin stops: a reward that put somebody in
     * adventure mode must not outlive a restart. A crash skips this; keep undos to things a crash may leave behind.
     */
    public void finishAll() {
        pendingUndo.keySet().forEach(slot -> {
            List<String> undo = pendingUndo.remove(slot);
            generations.remove(slot);
            if (undo != null) {
                dispatch(undo);
            }
        });
    }

    private void dispatch(List<String> commands) {
        for (String command : commands) {
            try {
                if (!Bukkit.dispatchCommand(Bukkit.getConsoleSender(), command)) {
                    log.warn("The command '{}' from an action is unknown.", command);
                }
            } catch (RuntimeException failed) {
                log.warn(failed, "The command '{}' from an action failed", command);
            }
        }
    }

    private void attribute(Player player, PlayerAction.Attribute a) {
        var type = lookup(Registry.ATTRIBUTE, a.attribute(), "attribute");
        AttributeInstance instance = type == null ? null : player.getAttribute(type);
        if (instance == null) {
            return;
        }
        NamespacedKey key = new NamespacedKey(plugin, "timed_" + a.attribute().replaceAll("[^a-z0-9_]", "_"));
        instance.removeModifier(key);
        // multiply 0 = none of it, 0.4 = 40 %: MULTIPLY_SCALAR_1 adds (factor - 1) times the total
        instance.addTransientModifier(new AttributeModifier(key, a.multiply() - 1.0, AttributeModifier.Operation.MULTIPLY_SCALAR_1));
        String slot = player.getUniqueId() + "/" + key;
        long generation = counter.incrementAndGet();
        generations.put(slot, generation);
        Scheduling.entityLater(plugin, player, a.seconds() * 20L, () -> {
            // a later run of the same attribute restarted the time; only the newest one ends it
            if (generations.remove(slot, generation)) {
                instance.removeModifier(key);
            }
        });
    }

    private static Component text(String text, Map<String, String> values) {
        return MINI.deserialize(PlayerActions.fillText(text, values));
    }

    private <T extends Keyed> T lookup(Registry<T> registry, String name, String what) {
        NamespacedKey key = NamespacedKey.fromString(name);
        T found = key == null ? null : registry.get(key);
        if (found == null) {
            log.warn("Unknown {} '{}' in an action; it is skipped.", what, name);
        }
        return found;
    }
}
