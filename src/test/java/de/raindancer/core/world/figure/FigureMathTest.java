package de.raindancer.core.world.figure;

import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

class FigureMathTest {

    /** A body at 6 px up with an arm hanging from its shoulder at 8 px, 3 px to the side. */
    private static final FigureModel MODEL = FigureModel.of(1f, List.of(
            Bone.root("body", new Vector3f(0, 6, 0), "test:body"),
            Bone.child("arm", "body", new Vector3f(3, 8, 0), "test:arm")));

    private static Vector3f origin(Matrix4f m) {
        return m.transformPosition(new Vector3f());
    }

    private static Vector3f point(Matrix4f m, float x, float y, float z) {
        return m.transformPosition(new Vector3f(x, y, z));
    }

    /** What the client draws: an item display turns its item half round about y before it applies the matrix. */
    private static Matrix4f asDrawn(Matrix4f display) {
        return new Matrix4f(display).rotateY((float) Math.PI);
    }

    @Test
    @DisplayName("the art's south face is the figure's front: yaw 0 shows it to the south, yaw -90 to the east")
    void artFacesForward() {
        Vector3f south = asDrawn(FigureMath.transforms(MODEL, Pose.REST, 0f).get("body"))
                .transformDirection(new Vector3f(0, 0, 1));
        assertThat(south.z).isCloseTo(1f, within(1e-5f));
        Vector3f east = asDrawn(FigureMath.transforms(MODEL, Pose.REST, -90f).get("arm"))
                .transformDirection(new Vector3f(0, 0, 1));
        assertThat(east.x).isCloseTo(1f, within(1e-5f));
    }

    @Test
    @DisplayName("at rest every bone sits at its pivot, in blocks")
    void rest() {
        Map<String, Matrix4f> at = FigureMath.transforms(MODEL, Pose.REST, 0f);
        assertThat(origin(at.get("body")).y).isCloseTo(6 / 16f, within(1e-5f));
        assertThat(origin(at.get("arm")).x).isCloseTo(3 / 16f, within(1e-5f));
        assertThat(origin(at.get("arm")).y).isCloseTo(8 / 16f, within(1e-5f));
    }

    @Test
    @DisplayName("a child turns with its parent")
    void childFollowsParent() {
        Pose bodyTurned = Pose.REST.with("body", BonePose.rotated(0, 90, 0));
        Vector3f arm = origin(FigureMath.transforms(MODEL, bodyTurned, 0f).get("arm"));
        // 3 px to +x, turned 90 degrees about y, ends on -z
        assertThat(arm.x).isCloseTo(0f, within(1e-5f));
        assertThat(arm.z).isCloseTo(-3 / 16f, within(1e-5f));
    }

    @Test
    @DisplayName("a raised arm swings its hand forward about the shoulder")
    void swingAboutPivot() {
        Pose raised = Pose.REST.with("arm", BonePose.rotated(-90, 0, 0));
        Matrix4f arm = FigureMath.transforms(MODEL, raised, 0f).get("arm");
        Vector3f hand = point(arm, 0, -5 / 16f, 0);
        assertThat(hand.y).isCloseTo(8 / 16f, within(1e-5f));
        assertThat(hand.z).isCloseTo(5 / 16f, within(1e-5f));
    }

    @Test
    @DisplayName("yaw turns the whole figure, scale shrinks it")
    void yawAndScale() {
        FigureModel half = FigureModel.of(0.5f, MODEL.bones());
        Vector3f arm = origin(FigureMath.transforms(half, Pose.REST, 180f).get("arm"));
        assertThat(arm.x).isCloseTo(-1.5f / 16f, within(1e-5f));
        assertThat(arm.y).isCloseTo(4 / 16f, within(1e-5f));
    }

    @Test
    @DisplayName("a model refuses a child before its parent, an unknown parent and twin names")
    void validation() {
        assertThatThrownBy(() -> FigureModel.of(1f, List.of(
                Bone.child("arm", "body", new Vector3f(), "x:a"), Bone.root("body", new Vector3f(), "x:b"))))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("arm");
        assertThatThrownBy(() -> FigureModel.of(1f, List.of(Bone.child("arm", "nope", new Vector3f(), "x:a"))))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> FigureModel.of(1f, List.of(
                Bone.root("a", new Vector3f(), "x:a"), Bone.root("a", new Vector3f(), "x:b"))))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("a scaled bone draws its own display smaller, about its joint, and its children stay full size")
    void scaledBone() {
        FigureModel held = FigureModel.of(1f, List.of(
                Bone.root("body", new Vector3f(0, 6, 0), "test:body").scaled(0.5f),
                Bone.child("arm", "body", new Vector3f(3, 8, 0), "test:arm")));
        Map<String, Matrix4f> at = FigureMath.transforms(held, Pose.REST, 0f);
        assertThat(origin(at.get("body")).y).as("the joint stays put").isCloseTo(6 / 16f, within(1e-5f));
        assertThat(point(asDrawn(at.get("body")), 1, 0, 0).x).as("a block of model is half a block").isCloseTo(0.5f, within(1e-5f));
        assertThat(point(asDrawn(at.get("arm")), 1, 0, 0).x - origin(at.get("arm")).x).as("the child is not shrunk")
                .isCloseTo(1f, within(1e-5f));
        assertThat(origin(at.get("arm")).x).as("nor moved").isCloseTo(3 / 16f, within(1e-5f));
    }

    @Test
    @DisplayName("a bone is full size unless told otherwise, and the old four-part form still makes one")
    void defaultScale() {
        assertThat(new Bone("arm", null, new Vector3f(), "test:arm").scale()).isEqualTo(1f);
        assertThatThrownBy(() -> Bone.root("arm", new Vector3f(), "test:arm").scaled(0f))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
