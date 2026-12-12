package de.raindancer.core.world.figure;

import de.raindancer.core.platform.client.BedrockOnly;
import de.raindancer.core.platform.util.Scheduling;
import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;
import org.bukkit.util.EulerAngle;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * A figure standing in the world: one item display per {@link Bone} and an interaction box to click, none of them
 * saved with the chunk, so whoever owns the figure puts it back when the chunk loads. Every pose change is sent with
 * the client's own interpolation, so a pose every couple of ticks looks smooth.
 *
 * <p>Geyser draws no display entities. A figure told {@link #forBedrock which looks Bedrock has} also stands there
 * for Bedrock players as small armor stands only they see, one per bone, posed with it.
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
    private final Map<String, String> wearing = new LinkedHashMap<>();
    private final Map<String, ArmorStand> standIns = new LinkedHashMap<>();
    private Set<String> bedrockLooks = Set.of();
    private NamespacedKey tagKey;
    private String tag;
    private Location location;
    private Location movedFrom;
    private long moveStart;
    private int moveTicks;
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
        for (Bone bone : model.bones()) {
            if (bone.model() != null) {
                wearing.put(bone.name(), bone.model());
            }
        }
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
        Figure figure = new Figure(plugin, model, hitbox, parts, spot);
        figure.tagKey = tagKey;
        figure.tag = tag;
        return figure;
    }

    /**
     * Stands here for Bedrock players too: every bone gets a small armor stand only they see, wearing the bone's look
     * if it is one of {@code looks} (a resource pack and Geyser mapping must turn that paper into a wearable with the
     * bone's geometry), or holding a plain item a bone shows ({@code minecraft:wheat}) in its hand. Bones with any
     * other look show nothing on Bedrock. Calling it again changes nothing.
     */
    public void forBedrock(Set<String> looks) {
        if (!standIns.isEmpty() || !hitbox.isValid()) {
            return;
        }
        bedrockLooks = Set.copyOf(looks);
        for (String bone : wearing.keySet()) {
            ArmorStand stand = location.getWorld().spawn(location, ArmorStand.class, made -> {
                made.setPersistent(false);
                made.setSmall(true);
                made.setInvisible(true);
                made.setMarker(true);
                made.setGravity(false);
                made.setBasePlate(false);
                made.setArms(true);
                made.setInvulnerable(true);
                made.setSilent(true);
                made.setVisibleByDefault(false);
                for (EquipmentSlot slot : EquipmentSlot.values()) {
                    if (slot != EquipmentSlot.BODY && slot != EquipmentSlot.SADDLE) {
                        made.addEquipmentLock(slot, ArmorStand.LockType.REMOVING_OR_CHANGING);
                    }
                }
                made.getPersistentDataContainer().set(tagKey, PersistentDataType.STRING, tag);
            });
            standIns.put(bone, stand);
            BedrockOnly.show(plugin, stand);
            equip(bone);
        }
        placeStandIns(shown, location);
    }

    /** Whether {@code model} is a plain game item, which a stand-in holds in its hand rather than wears. */
    private static Optional<Material> plainItem(String model) {
        NamespacedKey key = model == null ? null : NamespacedKey.fromString(model);
        if (key == null || !NamespacedKey.MINECRAFT.equals(key.getNamespace())) {
            return Optional.empty();
        }
        Material material = org.bukkit.Registry.MATERIAL.get(key);
        return material != null && material.isItem() && !material.isAir() ? Optional.of(material) : Optional.empty();
    }

    private void equip(String bone) {
        ArmorStand stand = standIns.get(bone);
        if (stand == null || !stand.isValid()) {
            return;
        }
        String model = wearing.get(bone);
        Optional<Material> item = plainItem(model);
        stand.getEquipment().setHelmet(model != null && bedrockLooks.contains(model) ? itemOf(model) : null);
        stand.getEquipment().setItemInMainHand(item.map(ItemStack::new).orElse(null));
        stand.setRightArmPose(item.isPresent() ? radians(StandIns.ARM_FORWARD) : EulerAngle.ZERO);
    }

    private static EulerAngle radians(Vector3f degrees) {
        return new EulerAngle(Math.toRadians(degrees.x), Math.toRadians(degrees.y), Math.toRadians(degrees.z));
    }

    /** Puts every stand-in where its bone is in {@code pose}, with the figure standing at {@code at}. */
    private void placeStandIns(Pose pose, Location at) {
        if (standIns.isEmpty()) {
            return;
        }
        Map<String, FigureMath.Frame> frames = FigureMath.frames(model, pose);
        standIns.forEach((bone, stand) -> {
            if (!stand.isValid()) {
                return;
            }
            boolean hand = plainItem(wearing.get(bone)).isPresent();
            FigureMath.Frame frame = frames.get(bone);
            Vector3f offset = StandIns.standAt(frame.pivot(), hand, at.getYaw());
            Location spot = at.clone().add(offset.x, offset.y, offset.z);
            spot.setYaw(at.getYaw());
            spot.setPitch(0);
            if (spot.distanceSquared(stand.getLocation()) > 1e-6
                    || Float.compare(spot.getYaw(), stand.getLocation().getYaw()) != 0) {
                stand.teleportAsync(spot);
            }
            stand.setHeadPose(hand ? EulerAngle.ZERO : radians(StandIns.headPose(frame.rotation())));
        });
    }

    /** Where the figure stands this tick: partway along a {@link #moveTo walk}, or where it is. */
    private Location standingAt() {
        if (movedFrom == null || moveTicks <= 0 || tick - moveStart >= moveTicks) {
            return location.clone();
        }
        double t = (double) (tick - moveStart) / moveTicks;
        Location at = location.clone();
        at.setX(movedFrom.getX() + (location.getX() - movedFrom.getX()) * t);
        at.setY(movedFrom.getY() + (location.getY() - movedFrom.getY()) * t);
        at.setZ(movedFrom.getZ() + (location.getZ() - movedFrom.getZ()) * t);
        return at;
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
        all.addAll(standIns.values());
        return all;
    }

    /** Gives one bone another look: a lamp that lights, a badge in a new colour. A bone without a display is ignored. */
    public void dress(String bone, String model) {
        ItemDisplay part = parts.get(bone);
        if (part != null && part.isValid()) {
            part.setItemStack(itemOf(model));
            wearing.put(bone, model);
            equip(bone);
        }
    }

    /** Shows nothing on one bone until it is {@link #dress dressed} again: an empty hand. */
    public void undress(String bone) {
        ItemDisplay part = parts.get(bone);
        if (part != null && part.isValid()) {
            part.setItemStack(ItemStack.empty());
            wearing.put(bone, null);
            equip(bone);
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
        placeStandIns(pose, standingAt());
    }

    /** Walks or turns to {@code to} (its yaw is the figure's), sliding there over {@code ticks}. */
    public void moveTo(Location to, int ticks) {
        Location upright = to.clone();
        upright.setYaw(0);
        upright.setPitch(0);
        boolean turned = Float.compare(to.getYaw(), location.getYaw()) != 0;
        // the stand-ins cannot glide like a display; a playing animation steps them along the way
        movedFrom = standingAt();
        moveStart = tick;
        moveTicks = driver == null || driver.isCancelled() ? 0 : ticks;
        location = to.clone();
        location.setPitch(0);
        for (ItemDisplay part : parts.values()) {
            part.setTeleportDuration(Math.max(0, Math.min(59, ticks)));
            part.teleportAsync(upright);
        }
        hitbox.teleportAsync(upright);
        if (turned) {
            show(shown, ticks);
        } else if (moveTicks == 0) {
            placeStandIns(shown, location);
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
        standIns.values().forEach(stand -> {
            BedrockOnly.forget(stand);
            stand.remove();
        });
        hitbox.remove();
    }
}
