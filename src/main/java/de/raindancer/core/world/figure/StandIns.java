package de.raindancer.core.world.figure;

import org.joml.Matrix3f;
import org.joml.Vector3f;

/**
 * The arithmetic of a figure's Bedrock stand-ins. Geyser draws no display entities, so for Bedrock players every bone
 * is a small invisible armor stand: one wearing the bone's model as a helmet and turning its head the way the bone
 * turns, or, for a bone showing a plain item, one holding it out in its right hand. Placing one stand per bone keeps
 * the figure's own joints; one stand for the whole figure would bend at an armor stand's.
 */
final class StandIns {

    /** A small stand's neck, which its head turns about: Bedrock's armor stand head pivot, 24 px, at half size. */
    static final float NECK = 24 / 32f;
    /** A small stand's right hand with its arm held straight forward ({@link #ARM_FORWARD}): shoulder plus arm. */
    static final Vector3f HAND = new Vector3f(-5 / 32f, 22 / 32f, 10 / 32f);
    /** The right arm's pose, degrees, that holds it straight forward. */
    static final Vector3f ARM_FORWARD = new Vector3f(-90, 0, 0);

    /** An armor stand's model is drawn upside down and back to front: y and z flipped against the world. */
    private static final Matrix3f MODEL = new Matrix3f().scaling(1, -1, -1);

    private StandIns() {
    }

    /**
     * The head pose, degrees x, y, z, that turns a stand's head the way {@code rotation} (in the figure's frame) turns
     * the bone. An armor stand applies its pose z first, then y, then x, in its model's space.
     */
    static Vector3f headPose(Matrix3f rotation) {
        Matrix3f inModel = new Matrix3f(MODEL).mul(rotation).mul(MODEL);
        Vector3f radians = inModel.getEulerAnglesZYX(new Vector3f());
        return new Vector3f((float) Math.toDegrees(radians.x), (float) Math.toDegrees(radians.y),
                (float) Math.toDegrees(radians.z));
    }

    /**
     * Where the stand for a bone with its joint at {@code pivot} (blocks, the figure's frame) stands, from the figure's
     * spot, for a figure turned to {@code yaw}: its neck, or for a {@code hand} stand its right hand, on the joint.
     */
    static Vector3f standAt(Vector3f pivot, boolean hand, float yaw) {
        Vector3f local = hand ? new Vector3f(pivot).sub(HAND) : new Vector3f(pivot).sub(0, NECK, 0);
        return new Matrix3f().rotateY((float) Math.toRadians(-yaw)).transform(local);
    }
}
