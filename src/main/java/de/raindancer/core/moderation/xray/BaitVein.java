package de.raindancer.core.moderation.xray;

/**
 * One fake vein, or one that is only kept as a control.
 *
 * @param layer 0 for a vein clients are shown, above that for a control nobody ever sees
 * @param shape three offsets from the anchor per block, the anchor's own first; shared, never changed
 */
public record BaitVein(int layer, OreKind kind, int x, int y, int z, byte[] shape) {

    /** No block of a vein is more steps than this from its anchor. */
    public static final int EXTENT = 2;

    public boolean shown() {
        return layer == 0;
    }

    public int size() {
        return shape.length / 3;
    }

    public int blockX(int i) {
        return x + shape[3 * i];
    }

    public int blockY(int i) {
        return y + shape[3 * i + 1];
    }

    public int blockZ(int i) {
        return z + shape[3 * i + 2];
    }

    boolean covers(int bx, int by, int bz) {
        for (int i = 0; i < size(); i++) {
            if (blockX(i) == bx && blockY(i) == by && blockZ(i) == bz) {
                return true;
            }
        }
        return false;
    }

    /** Whether any of its blocks is at most {@code distance} steps from a position. */
    public boolean near(int px, int py, int pz, int distance) {
        if (Math.abs(y - py) + Math.abs(x - px) + Math.abs(z - pz) > distance + EXTENT) {
            return false;
        }
        for (int i = 0; i < size(); i++) {
            if (Math.abs(blockX(i) - px) + Math.abs(blockY(i) - py) + Math.abs(blockZ(i) - pz) <= distance) {
                return true;
            }
        }
        return false;
    }

    /**
     * Whether it may lie here: all of it in rock its kind sits in, farther than the sight distance from open space, and
     * no real ore touching it, so a bait never runs into a real vein.
     */
    public boolean fits(BlockView view, Rock rock, int distance) {
        for (int i = 0; i < size(); i++) {
            if (rock.fake(kind, view.at(blockX(i), blockY(i), blockZ(i))) == null) {
                return false;
            }
        }
        if (!SightDistance.sealedAll(view, rock, this, distance)) {
            return false;
        }
        for (int i = 0; i < size(); i++) {
            for (int dx = -1; dx <= 1; dx++) {
                for (int dy = -1; dy <= 1; dy++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        if (rock.ore(view.at(blockX(i) + dx, blockY(i) + dy, blockZ(i) + dz)) != null) {
                            return false;
                        }
                    }
                }
            }
        }
        return true;
    }
}
