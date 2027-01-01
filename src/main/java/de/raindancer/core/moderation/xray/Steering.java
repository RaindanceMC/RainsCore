package de.raindancer.core.moderation.xray;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.SplittableRandom;

/**
 * Whether a tunnel turned toward ore nobody could see. Every hidden ore around the bend is paired with plain rock just
 * as well hidden, at the same distance and height but another direction; to somebody without an x-ray the two are the
 * same thing. Unpaired, honest miners would look guilty: they turn toward rock they have not dug, where ore is.
 */
final class Steering {

    private static final int RADIUS = 8;
    /** Nearer than this, a direction says nothing. */
    private static final int NEAREST = 3;
    /** Hidden means nothing open within this many blocks. */
    private static final int DEPTH = 2;
    private static final int ATTEMPTS = 24;
    private static final double DECISIVE_DEGREES = 15;

    private final Rock rock;
    private final Set<OreKind> watched;

    Steering(Rock rock, Set<OreKind> watched) {
        this.rock = rock;
        this.watched = watched;
    }

    /** @return above 0 if the turn favoured ore, below 0 if it favoured rock, 0 if it says nothing */
    int judge(BlockView view, Miner miner, DigPath.Bend bend) {
        List<int[]> ores = new ArrayList<>();
        for (int dx = -RADIUS; dx <= RADIUS; dx++) {
            for (int dy = -RADIUS; dy <= RADIUS; dy++) {
                for (int dz = -RADIUS; dz <= RADIUS; dz++) {
                    if (inRange(dx, dy, dz)) {
                        OreKind kind = rock.ore(view.at(bend.x() + dx, bend.y() + dy, bend.z() + dz));
                        if (kind != null && watched.contains(kind)) {
                            ores.add(new int[]{dx, dy, dz});
                        }
                    }
                }
            }
        }
        miner.visibleAround(bend.x(), bend.z(), 1, vein -> {
            for (int i = 0; i < vein.size(); i++) {
                int[] at = {vein.blockX(i) - bend.x(), vein.blockY(i) - bend.y(), vein.blockZ(i) - bend.z()};
                if (inRange(at[0], at[1], at[2])) {
                    ores.add(at);
                }
            }
        });
        if (ores.isEmpty()) {
            return 0;
        }
        SplittableRandom random = new SplittableRandom(BlockKey.of(bend.x(), bend.y(), bend.z()));
        int balance = 0;
        for (int[] ore : ores) {
            int[] control = hidden(view, bend, ore) ? control(view, miner, bend, ore, random) : null;
            if (control != null) {
                balance += favours(bend, ore) - favours(bend, control);
            }
        }
        return balance;
    }

    private static boolean inRange(int dx, int dy, int dz) {
        int squared = dx * dx + dy * dy + dz * dz;
        return squared >= NEAREST * NEAREST && squared <= RADIUS * RADIUS;
    }

    private int[] control(BlockView view, Miner miner, DigPath.Bend bend, int[] ore, SplittableRandom random) {
        double flat = Math.sqrt(ore[0] * ore[0] + ore[2] * ore[2]);
        for (int attempt = 0; attempt < ATTEMPTS; attempt++) {
            double angle = random.nextDouble() * 2 * Math.PI;
            int[] at = {(int) Math.round(flat * Math.cos(angle)), ore[1], (int) Math.round(flat * Math.sin(angle))};
            int x = bend.x() + at[0];
            int y = bend.y() + at[1];
            int z = bend.z() + at[2];
            if (rock.hosts(view.at(x, y, z)) && miner.fakeAt(x, y, z) == null && hidden(view, bend, at)) {
                return at;
            }
        }
        return null;
    }

    private boolean hidden(BlockView view, DigPath.Bend bend, int[] at) {
        for (int dx = -DEPTH; dx <= DEPTH; dx++) {
            for (int dy = -DEPTH; dy <= DEPTH; dy++) {
                for (int dz = -DEPTH; dz <= DEPTH; dz++) {
                    if (rock.open(view.at(bend.x() + at[0] + dx, bend.y() + at[1] + dy, bend.z() + at[2] + dz))) {
                        return false;
                    }
                }
            }
        }
        return true;
    }

    private static int favours(DigPath.Bend bend, int[] target) {
        double turned = DigPath.degrees(bend.before(), target) - DigPath.degrees(bend.after(), target);
        return turned > DECISIVE_DEGREES ? 1 : turned < -DECISIVE_DEGREES ? -1 : 0;
    }
}
