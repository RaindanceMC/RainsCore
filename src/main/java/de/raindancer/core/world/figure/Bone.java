package de.raindancer.core.world.figure;

import org.joml.Vector3f;

/**
 * One part of a figure, drawn by one item display. Its item model is made with the bone's pivot at the model's centre
 * (8, 8, 8), so turning the bone turns it about the joint.
 *
 * @param parent the bone it hangs from, or {@code null} for one hanging from the figure itself
 * @param pivot  where its joint is, in pixels in the figure's own space at rest (16 to a block, y up, z forward)
 * @param model  its item model key ({@code namespace:path}), or {@code null} for a bone that only carries others
 */
public record Bone(String name, String parent, Vector3f pivot, String model) {

    public Bone {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("A bone needs a name");
        }
        pivot = new Vector3f(pivot);
    }

    public static Bone root(String name, Vector3f pivot, String model) {
        return new Bone(name, null, pivot, model);
    }

    public static Bone child(String name, String parent, Vector3f pivot, String model) {
        return new Bone(name, parent, pivot, model);
    }

    @Override
    public Vector3f pivot() {
        return new Vector3f(pivot);
    }
}
