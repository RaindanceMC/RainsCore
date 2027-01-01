package de.raindancer.core.moderation.xray;

import java.util.ArrayDeque;
import java.util.Deque;

/**
 * The last few places a player dug, for spotting where a tunnel changes direction. Directions are taken over three
 * blocks each, so the two-high rhythm of feet-then-head digging is not a turn.
 */
final class DigPath {

    private static final int SPAN = 3;
    private static final double TURN_DEGREES = 35;

    private final Deque<int[]> recent = new ArrayDeque<>();
    /** Digs still to go before another bend may be reported: one corner is one bend, not three. */
    private int quiet;

    /** Where a tunnel turned, and its direction before and after. */
    record Bend(int x, int y, int z, int[] before, int[] after) {
    }

    /** @return the bend this dig completes, or null */
    Bend dug(int x, int y, int z) {
        int[] last = recent.peekLast();
        if (last != null && last[0] == x && last[2] == z && Math.abs(last[1] - y) <= 1) {
            return null;   // the other half of a two-high tunnel
        }
        if (last != null && Math.abs(last[0] - x) + Math.abs(last[1] - y) + Math.abs(last[2] - z) > 6) {
            recent.clear();
        }
        recent.addLast(new int[]{x, y, z});
        if (recent.size() > 2 * SPAN + 1) {
            recent.removeFirst();
        }
        if (recent.size() < 2 * SPAN + 1) {
            return null;
        }
        if (quiet > 0) {
            quiet--;
            return null;
        }
        int[][] points = recent.toArray(int[][]::new);
        int[] middle = points[SPAN];
        int[] before = {middle[0] - points[0][0], middle[1] - points[0][1], middle[2] - points[0][2]};
        int[] after = {x - middle[0], y - middle[1], z - middle[2]};
        if (degrees(before, after) < TURN_DEGREES) {
            return null;
        }
        quiet = 2 * SPAN;
        return new Bend(middle[0], middle[1], middle[2], before, after);
    }

    static double degrees(int[] a, int[] b) {
        double lengths = Math.sqrt((double) dot(a, a) * dot(b, b));
        return lengths == 0 ? 0 : Math.toDegrees(Math.acos(Math.clamp(dot(a, b) / lengths, -1, 1)));
    }

    private static int dot(int[] a, int[] b) {
        return a[0] * b[0] + a[1] * b[1] + a[2] * b[2];
    }
}
