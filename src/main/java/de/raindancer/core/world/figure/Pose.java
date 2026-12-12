package de.raindancer.core.world.figure;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/** A whole figure's stance: a {@link BonePose} per bone, every bone not named stands at rest. */
public record Pose(Map<String, BonePose> bones) {

    public static final Pose REST = new Pose(Map.of());

    public Pose {
        bones = Map.copyOf(bones);
    }

    public BonePose of(String bone) {
        return bones.getOrDefault(bone, BonePose.REST);
    }

    public Pose with(String bone, BonePose pose) {
        Map<String, BonePose> changed = new HashMap<>(bones);
        changed.put(bone, pose);
        return new Pose(changed);
    }

    /** Both poses on top of each other: an idle bob plus a swinging arm. */
    public Pose plus(Pose other) {
        Map<String, BonePose> sum = new HashMap<>(bones);
        other.bones.forEach((bone, pose) -> sum.merge(bone, pose, BonePose::plus));
        return new Pose(sum);
    }

    public Pose lerp(Pose to, float t) {
        Set<String> names = new HashSet<>(bones.keySet());
        names.addAll(to.bones.keySet());
        Map<String, BonePose> mixed = new HashMap<>();
        for (String name : names) {
            mixed.put(name, of(name).lerp(to.of(name), t));
        }
        return new Pose(mixed);
    }
}
