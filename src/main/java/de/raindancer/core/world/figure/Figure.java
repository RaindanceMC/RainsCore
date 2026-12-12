package de.raindancer.core.world.figure;

import de.raindancer.core.platform.util.Scheduling;
import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;
import org.joml.Matrix4f;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * A figure standing in the world: one item display per {@link Bone} and an interaction box to click, none of them
 * saved with the chunk, so whoever owns the figure puts it back when the chunk loads. Every pose change is sent with
 * the client's own interpolation, so a pose every couple of ticks looks smooth.
 *
 * <p>Made, moved and posed on the thread of the region it stands in. A {@link #play running animation} ticks on the
 * hitbox's own scheduler and stops by itself when the figure goes away.
 */
public final class Figure {

    /** How often a playing animation sends a pose; the client blends between them. */
    public static final int STEP_TICKS = 2;

    private final Plugin plugin;
    private final FigureModel model;
    private final Interaction hitbox;
    private final Map<String, ItemDisplay> parts;
    private Location location;
    private Pose shown = Pose.REST;
    private Animation base = Animation.still(Pose.REST);
    private Animation action;
    private long tick;
    private long actionStart;
    private ScheduledTask driver;

    private Figure(Plugin plugin, FigureModel model, Interaction hitbox, Map<String, ItemDisplay> parts,
                   Location location) {
        this.plugin = plugin;
        this.model = model;
        this.hitbox = hitbox;
        this.parts = parts;
        this.location = location.clone();
    }

    /**
     * @param tag     written to the hitbox under {@code tagKey}, so a click listener knows whose figure it is
     * @param width   of the click box, in blocks
     * @param height  of the click box, in blocks
     */
    public static Figure spawn(Plugin plugin, Location at, FigureModel model, NamespacedKey tagKey, String tag,
                               float width, float height) {
        Location spot = at.clone();
        spot.setPitch(0);
        Location upright = spot.clone();
        upright.setYaw(0);
        Interaction hitbox = spot.getWorld().spawn(upright, Interaction.class, made -> {
            made.setPersistent(false);
            made.setInteractionWidth(width);
            made.setInteractionHeight(height);
            made.setResponsive(true);
            made.getPersistentDataContainer().set(tagKey, PersistentDataType.STRING, tag);
        });
        Map<String, ItemDisplay> parts = new LinkedHashMap<>();
        Map<String, Matrix4f> rest = FigureMath.transforms(model, Pose.REST, spot.getYaw());
        for (Bone bone : model.bones()) {
            if (bone.model() == null) {
                continue;
            }
            ItemDisplay part = spot.getWorld().spawn(upright, ItemDisplay.class, made -> {
                made.setPersistent(false);
                made.setItemStack(itemOf(bone.model()));
                made.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.NONE);
                made.setTransformationMatrix(rest.get(bone.name()));
                made.setTeleportDuration(STEP_TICKS);
                made.getPersistentDataContainer().set(tagKey, PersistentDataType.STRING, tag);
            });
            parts.put(bone.name(), part);
        }
        return new Figure(plugin, model, hitbox, parts, spot);
    }

    /** A paper carrying {@code model} as its item model: what each bone's display shows. */
    public static ItemStack itemOf(String model) {
        ItemStack item = new ItemStack(Material.PAPER);
        ItemMeta meta = item.getItemMeta();
        meta.setItemModel(NamespacedKey.fromString(model));
        item.setItemMeta(meta);
        return item;
    }

    public UUID id() {
        return hitbox.getUniqueId();
    }

    public Location location() {
        return location.clone();
    }

    public FigureModel model() {
        return model;
    }

    public boolean alive() {
        return hitbox.isValid();
    }

    /** All entities the figure is made of, the hitbox first. */
    public List<Entity> entities() {
        List<Entity> all = new ArrayList<>();
        all.add(hitbox);
        all.addAll(parts.values());
        return all;
    }

    /** Gives one bone another look: a lamp that lights, a badge in a new colour. A bone without a display is ignored. */
    public void dress(String bone, String model) {
        ItemDisplay part = parts.get(bone);
        if (part != null && part.isValid()) {
            part.setItemStack(itemOf(model));
        }
    }

    /** Shows nothing on one bone until it is {@link #dress dressed} again: an empty hand. */
    public void undress(String bone) {
        ItemDisplay part = parts.get(bone);
        if (part != null && part.isValid()) {
            part.setItemStack(ItemStack.empty());
        }
    }

    /** Stands in {@code pose}, blending there over {@code ticks}. */
    public void show(Pose pose, int ticks) {
        shown = pose;
        Map<String, Matrix4f> at = FigureMath.transforms(model, pose, location.getYaw());
        parts.forEach((name, part) -> {
            part.setInterpolationDelay(0);
            part.setInterpolationDuration(Math.max(0, ticks));
            part.setTransformationMatrix(at.get(name));
        });
    }

    /** Walks or turns to {@code to} (its yaw is the figure's), sliding there over {@code ticks}. */
    public void moveTo(Location to, int ticks) {
        Location upright = to.clone();
        upright.setYaw(0);
        upright.setPitch(0);
        boolean turned = Float.compare(to.getYaw(), location.getYaw()) != 0;
        location = to.clone();
        location.setPitch(0);
        for (ItemDisplay part : parts.values()) {
            part.setTeleportDuration(Math.max(0, Math.min(59, ticks)));
            part.teleportAsync(upright);
        }
        hitbox.teleportAsync(upright);
        if (turned) {
            show(shown, ticks);
        }
    }

    /**
     * Loops {@code base} from now on; it keeps running under any {@link #act action}. Starts the driver if it is not
     * running.
     */
    public void play(Animation base) {
        this.base = base;
        if (driver == null || driver.isCancelled()) {
            driver = Scheduling.entityTimer(plugin, hitbox, 1, STEP_TICKS, ignored -> step(), this::stop);
        }
    }

    /** Plays {@code once} on top of the base animation (a swing while bobbing), replacing any unfinished one. */
    public void act(Animation once) {
        action = once;
        actionStart = tick;
    }

    public boolean acting() {
        return action != null && !action.finishedAt(tick - actionStart);
    }

    public Optional<Pose> shown() {
        return Optional.of(shown);
    }

    private void step() {
        tick += STEP_TICKS;
        Pose pose = base.poseAt(tick);
        if (action != null) {
            long into = tick - actionStart;
            pose = pose.plus(action.poseAt(into));
            if (action.finishedAt(into)) {
                action = null;
            }
        }
        show(pose, STEP_TICKS);
    }

    private void stop() {
        if (driver != null) {
            driver.cancel();
            driver = null;
        }
    }

    /** Takes the figure out of the world. */
    public void remove() {
        stop();
        parts.values().forEach(Entity::remove);
        hitbox.remove();
    }
}
