package de.raindancer.core.moderation.xray;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * One player while they play: the bait veins their client shows, the ore they know of, the way they dig. Touched only
 * by the thread that owns the player.
 */
public final class Miner {

    private static final int CHUNKS = 16;
    private static final int COUNTED = 512;

    final SeenOres seen = new SeenOres();
    final SeenOres[] ghosts = new SeenOres[XrayEngine.GHOSTS];
    final DigPath path = new DigPath();

    private static final class Held {
        final BaitVein vein;
        /** Whether the client still shows it; a dig that came near takes it back before the dig is finished. */
        boolean visible = true;

        Held(BaitVein vein) {
            this.vein = vein;
        }
    }

    private final Map<Long, List<Held>> shown = new HashMap<>();
    private final LinkedHashSet<BaitVein> counted = new LinkedHashSet<>();
    private BaitLayers layers;
    private final Map<Long, List<BaitVein>> nearby = new LinkedHashMap<>(CHUNKS, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Long, List<BaitVein>> eldest) {
            return size() > CHUNKS;
        }
    };

    public Miner() {
        for (int i = 0; i < ghosts.length; i++) {
            ghosts[i] = new SeenOres();
        }
    }

    /** Their client now has this chunk, showing these veins; often none. */
    public void lay(int chunkX, int chunkZ, List<BaitVein> veins) {
        List<Held> held = new ArrayList<>(veins.size());
        veins.forEach(vein -> held.add(new Held(vein)));
        shown.put(BlockKey.chunk(chunkX, chunkZ), held);
    }

    /** Whether baits were laid in this chunk for them. Where none were, controls would be no comparison. */
    boolean laid(int chunkX, int chunkZ) {
        return shown.containsKey(BlockKey.chunk(chunkX, chunkZ));
    }

    /** Their client dropped a chunk, and the veins with it. */
    public void chunkGone(int chunkX, int chunkZ) {
        shown.remove(BlockKey.chunk(chunkX, chunkZ));
    }

    public void forgetShown() {
        shown.clear();
    }

    /** The kind of fake ore their client shows at a position, or null. */
    public OreKind fakeAt(int x, int y, int z) {
        for (Held held : shown.getOrDefault(BlockKey.chunk(x >> 4, z >> 4), List.of())) {
            if (held.visible && held.vein.covers(x, y, z)) {
                return held.vein.kind();
            }
        }
        return null;
    }

    /** Ore they put there themselves is no secret to them. */
    public void knows(int x, int y, int z) {
        seen.add(x, y, z);
    }

    /** Blocks of fake ore their client shows right now. */
    public int showing() {
        int blocks = 0;
        for (List<Held> veins : shown.values()) {
            for (Held held : veins) {
                blocks += held.visible ? held.vein.size() : 0;
            }
        }
        return blocks;
    }

    /** Every vein their client shows with its anchor within so many chunks of a position. */
    public void visibleAround(int x, int z, int chunks, Consumer<BaitVein> each) {
        for (int cx = (x >> 4) - chunks; cx <= (x >> 4) + chunks; cx++) {
            for (int cz = (z >> 4) - chunks; cz <= (z >> 4) + chunks; cz++) {
                for (Held held : shown.getOrDefault(BlockKey.chunk(cx, cz), List.of())) {
                    if (held.visible) {
                        each.accept(held.vein);
                    }
                }
            }
        }
    }

    public void visibleEverywhere(Consumer<BaitVein> each) {
        for (List<Held> veins : shown.values()) {
            for (Held held : veins) {
                if (held.visible) {
                    each.accept(held.vein);
                }
            }
        }
    }

    /**
     * A dig is starting: these veins must be rock again before it is through. They still count once it is.
     *
     * @return the veins to take back
     */
    public List<BaitVein> withdraw(int x, int y, int z, int distance) {
        List<BaitVein> back = new ArrayList<>(0);
        int reach = distance + BaitVein.EXTENT;
        for (int cx = (x - reach) >> 4; cx <= (x + reach) >> 4; cx++) {
            for (int cz = (z - reach) >> 4; cz <= (z + reach) >> 4; cz++) {
                for (Held held : shown.getOrDefault(BlockKey.chunk(cx, cz), List.of())) {
                    if (held.visible && held.vein.near(x, y, z, distance)) {
                        held.visible = false;
                        back.add(held.vein);
                    }
                }
            }
        }
        return back;
    }

    /** Something else came near this vein: it goes for good and will not count. @return whether the client showed it */
    public boolean drop(BaitVein vein) {
        List<Held> veins = shown.get(BlockKey.chunk(vein.x() >> 4, vein.z() >> 4));
        if (veins == null) {
            return false;
        }
        for (int i = 0; i < veins.size(); i++) {
            if (veins.get(i).vein.equals(vein)) {
                return veins.remove(i).visible;
            }
        }
        return false;
    }

    boolean holds(BaitVein vein) {
        for (Held held : shown.getOrDefault(BlockKey.chunk(vein.x() >> 4, vein.z() >> 4), List.of())) {
            if (held.vein.equals(vein)) {
                return true;
            }
        }
        return false;
    }

    /** Whether this vein has not counted yet: walling it in and digging it out again proves nothing new. */
    boolean countOnce(BaitVein vein) {
        if (!counted.add(vein)) {
            return false;
        }
        if (counted.size() > COUNTED) {
            counted.removeFirst();
        }
        return true;
    }

    List<BaitVein> veinsIn(BaitLayers world, int chunkX, int chunkZ) {
        if (world != layers) {
            layers = world;
            nearby.clear();
        }
        return nearby.computeIfAbsent(BlockKey.chunk(chunkX, chunkZ), ignored -> world.in(chunkX, chunkZ));
    }
}
