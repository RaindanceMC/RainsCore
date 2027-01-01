package de.raindancer.core.moderation.xray;

import org.bukkit.World.Environment;

import java.nio.ByteBuffer;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.List;
import java.util.SplittableRandom;
import java.util.UUID;

/**
 * Where one world's bait veins lie: {@link #CONTROLS} + 1 layers drawn alike from a secret. Clients are shown the
 * first. The others exist only here, and are what makes the first one evidence: a miner who cannot see through stone
 * comes near a shown vein exactly as often as near a vein of any other layer, whatever they dig, wherever, with any
 * tool. Nothing about their digging has to be modelled or estimated.
 *
 * <p>The layers are the same for everybody and every visit, so comparing notes or coming back gives no bait away.
 */
public final class BaitLayers {

    public static final int CONTROLS = 15;
    /** The chance that the next vein an honest miner comes near is a shown one. */
    public static final double CHANCE = 1.0 / (CONTROLS + 1);

    private static final int SHAPES = 128;
    private static final byte[][] DIAMOND = shapes(1, 0.15, 0.25, 0.25, 0.2, 0.1, 0.05);
    private static final byte[][] GOLD = shapes(2, 0, 0, 0.1, 0.2, 0.25, 0.2, 0.15, 0.1);
    private static final byte[][] DEBRIS = shapes(3, 0.6, 0.3, 0.1);
    private static final int DIAMOND_TOP = 16;

    private final byte[] secret;
    private final UUID world;
    private final boolean nether;
    private final int bottom;
    private final int top;
    private final double perChunk;

    /** @param veinsPerTenChunks how full each layer is; 0 for none */
    public BaitLayers(byte[] secret, UUID world, Environment environment, int minY, int veinsPerTenChunks) {
        this.secret = secret.clone();
        this.world = world;
        this.nether = environment == Environment.NETHER;
        // Clear of bedrock and of the chunk's own edges, so a vein never needs a neighbouring chunk to be complete.
        this.bottom = nether ? 10 : minY + 1 + BaitVein.EXTENT;
        this.top = nether ? 118 : 40;
        this.perChunk = environment == Environment.NORMAL || nether ? Math.max(0, veinsPerTenChunks) / 10.0 : 0;
    }

    public boolean isEmpty() {
        return perChunk <= 0 || top <= bottom;
    }

    /** Whether any vein can be near this height at all. */
    boolean reaches(int y) {
        int near = SightDistance.MAX + BaitVein.EXTENT;
        return !isEmpty() && y >= bottom - near && y < top + near;
    }

    /** Every layer's veins in one chunk. */
    public List<BaitVein> in(int chunkX, int chunkZ) {
        return veins(chunkX, chunkZ, CONTROLS);
    }

    /** Only the veins clients are shown. */
    public List<BaitVein> shownIn(int chunkX, int chunkZ) {
        return veins(chunkX, chunkZ, 0);
    }

    private List<BaitVein> veins(int chunkX, int chunkZ, int lastLayer) {
        if (isEmpty()) {
            return List.of();
        }
        ByteBuffer drawn = draw(chunkX, chunkZ);
        long seed = drawn.getLong();
        long step = drawn.getLong() | 1;
        List<BaitVein> veins = new ArrayList<>((int) Math.ceil(perChunk * (lastLayer + 1)) + 2);
        for (int layer = 0; layer <= lastLayer; layer++) {
            SplittableRandom random = new SplittableRandom(seed + layer * step);
            int count = (int) perChunk + (random.nextDouble() < perChunk - (int) perChunk ? 1 : 0);
            for (int i = 0; i < count; i++) {
                int y = bottom + random.nextInt(top - bottom);
                OreKind kind = nether ? OreKind.ANCIENT_DEBRIS : y < DIAMOND_TOP ? OreKind.DIAMOND : OreKind.GOLD;
                byte[][] shapes = nether ? DEBRIS : y < DIAMOND_TOP ? DIAMOND : GOLD;
                int inner = 16 - 2 * BaitVein.EXTENT;
                veins.add(new BaitVein(layer, kind, (chunkX << 4) + BaitVein.EXTENT + random.nextInt(inner), y,
                        (chunkZ << 4) + BaitVein.EXTENT + random.nextInt(inner), shapes[random.nextInt(SHAPES)]));
            }
        }
        return veins;
    }

    /** Hashed rather than mixed: veins somebody has found must not lead back to the secret, and so to all the others. */
    private ByteBuffer draw(int chunkX, int chunkZ) {
        try {
            MessageDigest sha = MessageDigest.getInstance("SHA-256");
            sha.update(secret);
            return ByteBuffer.wrap(sha.digest(ByteBuffer.allocate(24).putLong(world.getMostSignificantBits())
                    .putLong(world.getLeastSignificantBits()).putInt(chunkX).putInt(chunkZ).array()));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    /** Compact blobs, sized like the game's own veins; {@code chances[i]} is the chance of {@code i + 1} blocks. */
    private static byte[][] shapes(long seed, double... chances) {
        SplittableRandom random = new SplittableRandom(seed);
        byte[][] shapes = new byte[SHAPES][];
        for (int s = 0; s < SHAPES; s++) {
            double roll = random.nextDouble();
            int size = 1;
            while (size < chances.length && (roll -= chances[size - 1]) >= 0) {
                size++;
            }
            List<int[]> blocks = new ArrayList<>(List.of(new int[3]));
            while (blocks.size() < size) {
                int[] from = blocks.get(random.nextInt(blocks.size()));
                int[] next = {from[0] + random.nextInt(-1, 2), from[1] + random.nextInt(-1, 2), from[2] + random.nextInt(-1, 2)};
                if (Math.abs(next[0]) + Math.abs(next[1]) + Math.abs(next[2]) <= BaitVein.EXTENT
                        && blocks.stream().noneMatch(block -> java.util.Arrays.equals(block, next))) {
                    blocks.add(next);
                }
            }
            shapes[s] = new byte[3 * size];
            for (int i = 0; i < 3 * size; i++) {
                shapes[s][i] = (byte) blocks.get(i / 3)[i % 3];
            }
        }
        return shapes;
    }
}
