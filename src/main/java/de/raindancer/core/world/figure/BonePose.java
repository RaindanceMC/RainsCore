package de.raindancer.core.world.figure;

import org.joml.Vector3f;

/**
 * How one bone stands apart from rest: turned about its pivot (degrees, x then y then z) and moved (pixels).
 * Never changed once made.
 */
public record BonePose(Vector3f rotation, Vector3f translation) {

    public static final BonePose REST = new BonePose(new Vector3f(), new Vector3f());

    public BonePose {
        rotation = new Vector3f(rotation);
        translation = new Vector3f(translation);
    }

    public static BonePose rotated(float x, float y, float z) {
        return new BonePose(new Vector3f(x, y, z), new Vector3f());
    }

    public static BonePose moved(float x, float y, float z) {
        return new BonePose(new Vector3f(), new Vector3f(x, y, z));
    }

    public BonePose plus(BonePose other) {
        return new BonePose(new Vector3f(rotation).add(other.rotation), new Vector3f(translation).add(other.translation));
    }

    public BonePose lerp(BonePose to, float t) {
        return new BonePose(new Vector3f(rotation).lerp(to.rotation, t), new Vector3f(translation).lerp(to.translation, t));
    }

    @Override
    public Vector3f rotation() {
        return new Vector3f(rotation);
    }

    @Override
    public Vector3f translation() {
        return new Vector3f(translation);
    }
}
