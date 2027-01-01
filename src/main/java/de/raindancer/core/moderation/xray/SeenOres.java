package de.raindancer.core.moderation.xray;

import java.util.LinkedHashSet;

/** Ore somebody knows about. Ore touching it is the same vein carrying on, which anybody would follow. */
final class SeenOres {

    private static final int CAPACITY = 1024;
    private final LinkedHashSet<Long> positions = new LinkedHashSet<>();

    void add(int x, int y, int z) {
        if (positions.add(BlockKey.of(x, y, z)) && positions.size() > CAPACITY) {
            positions.removeFirst();
        }
    }

    /** Whether it or any of its 26 neighbours has been seen. */
    boolean touches(int x, int y, int z) {
        for (int dx = -1; dx <= 1; dx++) {
            for (int dy = -1; dy <= 1; dy++) {
                for (int dz = -1; dz <= 1; dz++) {
                    if (positions.contains(BlockKey.of(x + dx, y + dy, z + dz))) {
                        return true;
                    }
                }
            }
        }
        return false;
    }
}
