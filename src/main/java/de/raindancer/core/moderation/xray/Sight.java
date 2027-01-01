package de.raindancer.core.moderation.xray;

import de.raindancer.core.internal.raytrace.BlockIterator;
import de.raindancer.core.internal.raytrace.BlockOcclusionCulling;

import org.bukkit.Material;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashSet;
import java.util.Set;

/** Whether somebody could simply see a vein: on a cave wall, in a ravine, through a gap. In doubt they could. */
final class Sight {

    /** No natural vein is bigger. */
    private static final int MAX_VEIN = 64;
    /** Players can place ore: a blob of it full of pockets must not cost a ray per block on every dig. */
    private static final int MAX_RAYS = 48;
    private static final double MAX_DISTANCE = 64;

    private final Rock rock;

    Sight(Rock rock) {
        this.rock = rock;
    }

    boolean sees(BlockView view, double eyeX, double eyeY, double eyeZ, int x, int y, int z) {
        OreKind kind = rock.ore(view.at(x, y, z));
        BlockIterator ray = new BlockIterator(0, 0, 0, 0, 0, 0);
        BlockOcclusionCulling culling = new BlockOcclusionCulling(ray::initializeNormalized,
                (bx, by, bz) -> closed(view, bx, by, bz), false);
        Set<Long> visited = new HashSet<>();
        Deque<Long> queue = new ArrayDeque<>();
        visited.add(BlockKey.of(x, y, z));
        queue.add(BlockKey.of(x, y, z));
        int rays = 0;
        while (!queue.isEmpty()) {
            long at = queue.poll();
            int ax = BlockKey.x(at);
            int ay = BlockKey.y(at);
            int az = BlockKey.z(at);
            if (near(eyeX - ax, eyeY - ay, eyeZ - az) && exposed(view, ax, ay, az)) {
                if (culling.isVisible(ax, ay, az, eyeX, eyeY, eyeZ, 0, 0, 0)) {
                    return true;
                }
                if (++rays >= MAX_RAYS) {
                    return false;
                }
            }
            for (int dx = -1; dx <= 1; dx++) {
                for (int dy = -1; dy <= 1; dy++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        if (visited.size() < MAX_VEIN && rock.ore(view.at(ax + dx, ay + dy, az + dz)) == kind
                                && visited.add(BlockKey.of(ax + dx, ay + dy, az + dz))) {
                            queue.add(BlockKey.of(ax + dx, ay + dy, az + dz));
                        }
                    }
                }
            }
        }
        return false;
    }

    private static boolean near(double dx, double dy, double dz) {
        return dx * dx + dy * dy + dz * dz <= MAX_DISTANCE * MAX_DISTANCE;
    }

    /** What may not be read hides what is behind it. */
    private boolean closed(BlockView view, int x, int y, int z) {
        Material type = view.at(x, y, z);
        return type == null || !rock.open(type);
    }

    private boolean exposed(BlockView view, int x, int y, int z) {
        return !closed(view, x + 1, y, z) || !closed(view, x - 1, y, z) || !closed(view, x, y + 1, z)
                || !closed(view, x, y - 1, z) || !closed(view, x, y, z + 1) || !closed(view, x, y, z - 1);
    }
}
