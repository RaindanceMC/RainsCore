package de.raindancer.core.world.figure;

import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Where each bone of a figure is, as the matrix its item display is given — relative to the figure's spot, in blocks,
 * the figure's yaw and scale already in it. Pure arithmetic, no server.
 */
public final class FigureMath {

    private static final float PIXEL = 1f / 16f;

    private FigureMath() {
    }

    /**
     * @param yaw degrees, as an entity's: 0 faces south (+z), 90 west
     */
    public static Map<String, Matrix4f> transforms(FigureModel model, Pose pose, float yaw) {
        Map<String, Matrix4f> world = new LinkedHashMap<>();
        Map<String, Vector3f> pivots = new HashMap<>();
        Matrix4f root = new Matrix4f().rotateY((float) Math.toRadians(-yaw)).scale(model.scale());
        for (Bone bone : model.bones()) {
            Vector3f pivot = bone.pivot();
            pivots.put(bone.name(), bone.pivot());
            Matrix4f parent = bone.parent() == null ? root : world.get(bone.parent());
            Vector3f from = bone.parent() == null ? new Vector3f() : pivots.get(bone.parent());
            BonePose stance = pose.of(bone.name());
            Vector3f rotation = stance.rotation();
            Vector3f local = pivot.sub(from).add(stance.translation()).mul(PIXEL);
            Matrix4f matrix = new Matrix4f(parent).translate(local)
                    .rotateXYZ((float) Math.toRadians(rotation.x), (float) Math.toRadians(rotation.y),
                            (float) Math.toRadians(rotation.z));
            world.put(bone.name(), matrix);
        }
        // An item display turns its item half round about y before drawing it; turning it back here makes the art's
        // south face the figure's front, the way yaw and the skeleton above already assume.
        Map<String, Matrix4f> drawn = new LinkedHashMap<>();
        for (Bone bone : model.bones()) {
            drawn.put(bone.name(), new Matrix4f(world.get(bone.name())).scale(bone.scale()).rotateY((float) Math.PI));
        }
        return drawn;
    }
}
