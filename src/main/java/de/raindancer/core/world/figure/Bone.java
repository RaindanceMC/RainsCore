package de.raindancer.core.world.figure;

import org.joml.Vector3f;

/**
 * One part of a figure, drawn by one item display. Its item model is made with the bone's pivot at the model's centre
 * (8, 8, 8), so turning the bone turns it about the joint.
 *
 * @param parent the bone it hangs from, or {@code null} for one hanging from the figure itself
 * @param pivot  where its joint is, in pixels in the figure's own space at rest (16 to a block, y up, z forward)
 * @param model  its item model key ({@code namespace:path}), or {@code null} for a bone that only carries others
 * @param scale  how big its own display is drawn, about its joint (1 is as modelled); its children are not scaled
 */
public record Bone(String name, String parent, Vector3f pivot, String model, float scale) {

    public Bone {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("A bone needs a name");
        }
        if (!(scale > 0)) {
            throw new IllegalArgumentException("A bone's scale must be above 0, was " + scale);
        }
        pivot = new Vector3f(pivot);
    }

    /** Full size: the form plugins built before bones could be scaled call. */
    public Bone(String name, String parent, Vector3f pivot, String model) {
        this(name, parent, pivot, model, 1f);
    }

    /** This bone, drawn {@code scale} times its size: a held item shrunk to fit a small hand. */
    public Bone scaled(float scale) {
        return new Bone(name, parent, pivot, model, scale);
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
