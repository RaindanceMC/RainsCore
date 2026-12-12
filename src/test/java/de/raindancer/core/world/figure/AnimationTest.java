package de.raindancer.core.world.figure;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

class AnimationTest {

    private static final Animation SWING = Animation.looping(List.of(
            new Animation.Keyframe(0, Pose.REST.with("arm", BonePose.rotated(0, 0, 0))),
            new Animation.Keyframe(10, Pose.REST.with("arm", BonePose.rotated(-90, 0, 0)))), 20);

    private static float armX(Pose pose) {
        return pose.of("arm").rotation().x;
    }

    @Test
    @DisplayName("between keyframes the pose is blended")
    void blends() {
        assertThat(armX(SWING.poseAt(5))).isCloseTo(-45f, within(1e-4f));
    }

    @Test
    @DisplayName("a loop runs back to its first frame and starts over")
    void loops() {
        assertThat(armX(SWING.poseAt(15))).isCloseTo(-45f, within(1e-4f));
        assertThat(armX(SWING.poseAt(20))).isCloseTo(0f, within(1e-4f));
        assertThat(armX(SWING.poseAt(25))).isCloseTo(-45f, within(1e-4f));
    }

    @Test
    @DisplayName("a one-off holds its last frame")
    void once() {
        Animation once = Animation.once(SWING.keyframes());
        assertThat(armX(once.poseAt(500))).isCloseTo(-90f, within(1e-4f));
        assertThat(once.finishedAt(500)).isTrue();
        assertThat(once.finishedAt(5)).isFalse();
    }

    @Test
    @DisplayName("a bone missing from a pose stands at rest")
    void missingBoneRests() {
        assertThat(SWING.poseAt(3).of("head")).isEqualTo(BonePose.REST);
    }

    @Test
    @DisplayName("keyframes must run forward and start at zero")
    void keyframesOrdered() {
        assertThatThrownBy(() -> Animation.once(List.of(new Animation.Keyframe(5, Pose.REST))))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Animation.once(List.of(new Animation.Keyframe(0, Pose.REST),
                new Animation.Keyframe(0, Pose.REST)))).isInstanceOf(IllegalArgumentException.class);
    }
}
