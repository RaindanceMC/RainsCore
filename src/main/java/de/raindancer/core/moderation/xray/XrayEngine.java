package de.raindancer.core.moderation.xray;

import org.bukkit.Material;

import java.util.List;
import java.util.Set;

/**
 * Judges every block somebody digs against what digging it blind would have brought. Three comparisons, each with
 * controls that only an x-ray tells from the real thing, all feeding one {@link Suspicion}:
 *
 * <ol>
 *   <li><b>Baits</b>: fake veins sealed in rock, against veins of the same kind nobody is shown ({@link BaitLayers}).</li>
 *   <li><b>Veins</b>: hidden ore the digging uncovered, against what the very same tunnel would have uncovered a few
 *       dozen blocks to the side. Same height, same terrain, same habits, so no ore rates have to be known.</li>
 *   <li><b>Turns</b>: toward hidden ore, against toward rock just as well hidden ({@link Steering}).</li>
 * </ol>
 */
public final class XrayEngine {

    static final int GHOSTS = 16;
    private static final int[][] SIDES = {{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}};
    private static final int[][] GHOST_OFFSETS = ghostOffsets();
    /** In the miner's favour: where others have dug before, a little less ore is left beside them than ahead of them. */
    private static final double BENEFIT_OF_DOUBT = 1.25;

    private final Rock rock;
    private final Set<OreKind> watched;
    private final Sight sight;
    private final Steering steering;

    public XrayEngine(Rock rock, Set<OreKind> watched) {
        this.rock = rock;
        this.watched = Set.copyOf(watched);
        this.sight = new Sight(rock);
        this.steering = new Steering(rock, this.watched);
    }

    /** Spread over all directions and 18 to 45 blocks, so no branch-mining pattern lines up with its own ghosts. */
    private static int[][] ghostOffsets() {
        int[][] offsets = new int[GHOSTS][];
        for (int i = 0; i < GHOSTS; i++) {
            double angle = Math.toRadians(137.508 * i);
            double radius = 18 + 1.8 * i;
            offsets[i] = new int[]{(int) Math.round(radius * Math.cos(angle)), (int) Math.round(radius * Math.sin(angle))};
        }
        return offsets;
    }

    /** Whether digging this block is mining at all. */
    public boolean judges(Material type) {
        return rock.natural(type);
    }

    /**
     * One block dug, while it still stands.
     *
     * @param distance how near open space may come to their baits, see {@link SightDistance}
     * @return bait veins their client still shows and must not any more
     */
    public List<BaitVein> dug(BlockView view, BaitLayers layers, Miner miner, MiningRecord record, String world,
                              int x, int y, int z, double eyeX, double eyeY, double eyeZ, int distance, long nowMillis) {
        OreKind ore = rock.ore(view.at(x, y, z));
        if (ore != null && watched.contains(ore)) {
            miner.seen.add(x, y, z);
        }
        record.step(world, x, y, z, MiningRecord.ROCK, nowMillis);
        uncover(view, miner, record, world, x, y, z, eyeX, eyeY, eyeZ, nowMillis);
        // Turning to dig out ore already seen is no secret.
        DigPath.Bend bend = ore == null ? miner.path.dug(x, y, z) : null;
        if (bend != null) {
            int favoured = steering.judge(view, miner, bend);
            if (favoured != 0) {
                record.turn(favoured > 0);
            }
        }
        return baits(view, layers, miner, record, world, x, y, z, distance, nowMillis);
    }

    private void uncover(BlockView view, Miner miner, MiningRecord record, String world, int x, int y, int z,
                         double eyeX, double eyeY, double eyeZ, long nowMillis) {
        int shown = 0;
        int ghostShown = 0;
        int veins = 0;
        int ghostVeins = 0;
        for (int[] side : SIDES) {
            int nx = x + side[0];
            int ny = y + side[1];
            int nz = z + side[2];
            Material type = view.at(nx, ny, nz);
            // The dug block still stands, so a neighbour it was the last cover of counts as sealed.
            if (!rock.natural(type) || !rock.sealed(view, nx, ny, nz)) {
                if (watched(rock.ore(type))) {
                    miner.seen.add(nx, ny, nz);
                }
                continue;
            }
            shown++;
            for (int ghost = 0; ghost < GHOSTS; ghost++) {
                int gx = nx + GHOST_OFFSETS[ghost][0];
                int gz = nz + GHOST_OFFSETS[ghost][1];
                Material there = view.at(gx, ny, gz);
                if (!rock.natural(there) || !rock.sealed(view, gx, ny, gz)) {
                    continue;
                }
                ghostShown++;
                if (watched(rock.ore(there))) {
                    ghostVeins += miner.ghosts[ghost].touches(gx, ny, gz) ? 0 : 1;
                    miner.ghosts[ghost].add(gx, ny, gz);
                }
            }
            OreKind ore = rock.ore(type);
            if (watched(ore)) {
                if (!miner.seen.touches(nx, ny, nz) && !sight.sees(view, eyeX, eyeY, eyeZ, nx, ny, nz)) {
                    veins++;
                    record.step(world, nx, ny, nz, ore.ordinal(), nowMillis);
                }
                miner.seen.add(nx, ny, nz);
            }
        }
        if (ghostShown == 0 || veins + ghostVeins == 0) {
            return;
        }
        double chance = BENEFIT_OF_DOUBT * shown / (BENEFIT_OF_DOUBT * shown + ghostShown);
        for (int i = 0; i < ghostVeins; i++) {
            record.find(false, chance);
        }
        for (int i = 0; i < veins; i++) {
            record.find(true, chance);
        }
    }

    private boolean watched(OreKind kind) {
        return kind != null && watched.contains(kind);
    }

    private List<BaitVein> baits(BlockView view, BaitLayers layers, Miner miner, MiningRecord record, String world,
                                 int x, int y, int z, int distance, long nowMillis) {
        int reach = distance + BaitVein.EXTENT;
        for (int cx = (x - reach) >> 4; cx <= (x + reach) >> 4; cx++) {
            for (int cz = (z - reach) >> 4; cz <= (z + reach) >> 4; cz++) {
                if (!miner.laid(cx, cz)) {
                    continue;
                }
                for (BaitVein vein : miner.veinsIn(layers, cx, cz)) {
                    if (!vein.near(x, y, z, distance) || vein.shown() && !miner.holds(vein)
                            || !vein.fits(view, rock, distance) || !miner.countOnce(vein)) {
                        continue;
                    }
                    record.bait(vein.shown());
                    if (vein.shown()) {
                        record.step(world, vein.x(), vein.y(), vein.z(), MiningRecord.BAIT, nowMillis);
                    }
                }
            }
        }
        return miner.withdraw(x, y, z, distance);
    }
}
