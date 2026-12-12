package de.raindancer.core.world.figure;

import java.util.List;

/**
 * Poses over time, blended between keyframes. A loop runs back to its first frame over {@code length} ticks and starts
 * over; a one-off holds its last frame.
 */
public record Animation(List<Keyframe> keyframes, boolean loop, int length) {

    public record Keyframe(int tick, Pose pose) {
    }

    public Animation {
        keyframes = List.copyOf(keyframes);
        if (keyframes.isEmpty() || keyframes.getFirst().tick() != 0) {
            throw new IllegalArgumentException("An animation's first keyframe is at tick 0");
        }
        for (int i = 1; i < keyframes.size(); i++) {
            if (keyframes.get(i).tick() <= keyframes.get(i - 1).tick()) {
                throw new IllegalArgumentException("Keyframes must run forward in time");
            }
        }
        if (loop && length <= keyframes.getLast().tick()) {
            throw new IllegalArgumentException("A loop must be longer than its last keyframe");
        }
    }

    public static Animation looping(List<Keyframe> keyframes, int length) {
        return new Animation(keyframes, true, length);
    }

    public static Animation once(List<Keyframe> keyframes) {
        return new Animation(keyframes, false, keyframes.getLast().tick());
    }

    public static Animation still(Pose pose) {
        return once(List.of(new Keyframe(0, pose)));
    }

    public boolean finishedAt(long tick) {
        return !loop && tick >= length;
    }

    public Pose poseAt(long tick) {
        long t = loop ? Math.floorMod(tick, length) : Math.min(Math.max(tick, 0), length);
        Keyframe before = keyframes.getFirst();
        for (Keyframe frame : keyframes) {
            if (frame.tick() <= t) {
                before = frame;
            } else {
                return blend(before, frame, t);
            }
        }
        if (loop) {
            Keyframe wrap = new Keyframe(length, keyframes.getFirst().pose());
            return blend(before, wrap, t);
        }
        return before.pose();
    }

    private static Pose blend(Keyframe from, Keyframe to, long tick) {
        float t = (tick - from.tick()) / (float) (to.tick() - from.tick());
        return from.pose().lerp(to.pose(), t);
    }
}
