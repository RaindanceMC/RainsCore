package de.raindancer.core.world.figure;

import org.joml.Matrix3f;
import org.joml.Vector3f;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

class StandInsTest {

    /** A body at 3 px with a head on it at 8 px, at 0.6 size like a minion. */
    private static final FigureModel MODEL = FigureModel.of(0.6f, List.of(
            Bone.root("body", new Vector3f(8, 3, 8), "test:body"),
            Bone.child("head", "body", new Vector3f(8, 8, 8), "test:head")));

    private static Vector3f headPose(Pose pose) {
        return StandIns.headPose(FigureMath.frames(MODEL, pose).get("head").rotation());
    }

    /** The armor stand's own reading of a pose: z, then y, then x, in a model space with y and z flipped. */
    private static Vector3f faceOfStand(Vector3f degrees) {
        Matrix3f model = new Matrix3f().rotationZYX((float) Math.toRadians(degrees.z), (float) Math.toRadians(degrees.y),
                (float) Math.toRadians(degrees.x));
        Matrix3f flip = new Matrix3f().scaling(1, -1, -1);
        return new Matrix3f(flip).mul(model).mul(flip).transform(new Vector3f(0, 0, 1));
    }

    @Test
    @DisplayName("at rest the stand's head is straight")
    void rest() {
        Vector3f pose = headPose(Pose.REST);
        assertThat(pose.length()).isCloseTo(0f, within(1e-3f));
    }

    @Test
    @DisplayName("a bone nodding forward nods the stand's head forward by as much: positive x, as an armor stand's")
    void nod() {
        Vector3f pose = headPose(Pose.REST.with("head", BonePose.rotated(26, 0, 0)));
        assertThat(pose.x).isCloseTo(26f, within(1e-3f));
        assertThat(pose.y).isCloseTo(0f, within(1e-3f));
    }

    @Test
    @DisplayName("parents count: a body leaning 10 and a head nodding 20 make a head down 30")
    void parentsCount() {
        Vector3f pose = headPose(Pose.REST.with("body", BonePose.rotated(10, 0, 0))
                .with("head", BonePose.rotated(20, 0, 0)));
        assertThat(pose.x).isCloseTo(30f, within(1e-3f));
    }

    @Test
    @DisplayName("any turn comes out the same: the stand's face points where the bone's front points")
    void anyTurn() {
        Pose pose = Pose.REST.with("body", BonePose.rotated(12, -20, 5)).with("head", BonePose.rotated(-15, 40, 8));
        Vector3f front = FigureMath.frames(MODEL, pose).get("head").rotation().transform(new Vector3f(0, 0, 1));
        Vector3f stand = faceOfStand(headPose(pose));
        assertThat(stand.distance(front)).isCloseTo(0f, within(1e-4f));
    }

    @Test
    @DisplayName("the stand's neck sits on the bone's joint, turned with the figure")
    void neckOnJoint() {
        Map<String, FigureMath.Frame> frames = FigureMath.frames(MODEL, Pose.REST);
        Vector3f joint = frames.get("head").pivot();
        assertThat(joint.y).isCloseTo(8 * 0.6f / 16, within(1e-5f));
        Vector3f stand = StandIns.standAt(joint, false, 0f);
        assertThat(stand.y + StandIns.NECK).isCloseTo(joint.y, within(1e-5f));
        assertThat(stand.x).isCloseTo(joint.x, within(1e-5f));
        // yaw -90 faces east: the figure's +z goes to +x
        Vector3f east = StandIns.standAt(new Vector3f(0, 0.5f, 1), false, -90f);
        assertThat(east.x).isCloseTo(1f, within(1e-5f));
        assertThat(east.z).isCloseTo(0f, within(1e-5f));
    }

    @Test
    @DisplayName("a hand stand puts its outstretched right hand on the joint")
    void handOnJoint() {
        Vector3f joint = new Vector3f(0.1f, 0.4f, 0.5f);
        Vector3f stand = StandIns.standAt(joint, true, 0f);
        assertThat(new Vector3f(stand).add(StandIns.HAND).distance(joint)).isCloseTo(0f, within(1e-5f));
    }
}
