package de.raindancer.core.moderation.xray;

/**
 * How near open space may come to a bait before the bait has to go.
 *
 * <p>A client breaks a block at once and tells the server afterwards; the real block behind it arrives a ping later.
 * A slow pickaxe is still busy by then. An instant one has broken several more blocks, so the faster somebody digs and
 * the higher their ping, the earlier a bait is taken back. Distances are steps along the axes: one broken block brings
 * open space at most one step closer.
 */
public final class SightDistance {

    /** Instant mining up to about 250 ms ping. Beyond that a bait can flash up for a moment. */
    public static final int MAX = 8;
    /** Up to a tick until the server handles the dig, and some jitter. */
    private static final int SERVER_DELAY_MILLIS = 75;
    /** Vanilla waits five ticks after a block that was not instant. */
    private static final int PAUSE_MILLIS = 250;

    private SightDistance() {
    }

    /** Dig progress per tick as vanilla works it out; what only slows digging (fatigue, water, air) is left out. */
    public static double progress(double toolSpeed, int hasteLevel, double breakSpeed, float hardness, boolean canHarvest) {
        if (hardness < 0) {
            return 0;
        }
        return hardness == 0 ? Double.POSITIVE_INFINITY
                : toolSpeed * (1 + 0.2 * Math.max(0, hasteLevel)) * breakSpeed / hardness / (canHarvest ? 30 : 100);
    }

    public static int of(double progressPerTick, int pingMillis) {
        if (progressPerTick <= 0) {
            return 1;
        }
        boolean instant = progressPerTick >= 1;
        long dig = instant ? 0 : (long) Math.ceil(1 / progressPerTick) * 50;
        long answer = Math.max(0, pingMillis) + SERVER_DELAY_MILLIS;
        if (answer < dig) {
            return 1;
        }
        long perBlock = instant ? 50 : dig + PAUSE_MILLIS;
        return (int) Math.min(MAX, 2 + (answer - dig) / perBlock);
    }

    /** Whether nothing within {@code distance} steps of a block is open, the block itself left out. */
    public static boolean sealed(BlockView view, Rock rock, int x, int y, int z, int distance) {
        for (int d = 1; d <= distance; d++) {
            for (int dx = -d; dx <= d; dx++) {
                int rest = d - Math.abs(dx);
                for (int dy = -rest; dy <= rest; dy++) {
                    int dz = rest - Math.abs(dy);
                    if (rock.open(view.at(x + dx, y + dy, z + dz)) || dz != 0 && rock.open(view.at(x + dx, y + dy, z - dz))) {
                        return false;
                    }
                }
            }
        }
        return true;
    }

    static boolean sealedAll(BlockView view, Rock rock, BaitVein vein, int distance) {
        for (int i = 0; i < vein.size(); i++) {
            if (!sealed(view, rock, vein.blockX(i), vein.blockY(i), vein.blockZ(i), distance)) {
                return false;
            }
        }
        return true;
    }
}
