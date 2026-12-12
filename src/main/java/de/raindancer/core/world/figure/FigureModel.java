package de.raindancer.core.world.figure;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * What a figure is made of: its bones, parents before children, and how big it stands (1 = a pixel is a sixteenth of
 * a block).
 */
public record FigureModel(float scale, List<Bone> bones) {

    public FigureModel {
        bones = List.copyOf(bones);
        Set<String> seen = new HashSet<>();
        for (Bone bone : bones) {
            if (bone.parent() != null && !seen.contains(bone.parent())) {
                throw new IllegalArgumentException("Bone " + bone.name() + " comes before its parent " + bone.parent()
                        + ", or that parent does not exist");
            }
            if (!seen.add(bone.name())) {
                throw new IllegalArgumentException("Two bones are called " + bone.name());
            }
        }
        if (!(scale > 0f)) {
            throw new IllegalArgumentException("A figure's scale must be above 0");
        }
    }

    public static FigureModel of(float scale, List<Bone> bones) {
        return new FigureModel(scale, bones);
    }
}
