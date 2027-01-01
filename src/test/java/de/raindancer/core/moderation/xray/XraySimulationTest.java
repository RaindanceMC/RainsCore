package de.raindancer.core.moderation.xray;

import org.bukkit.Material;
import org.bukkit.World.Environment;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Random;
import java.util.UUID;
import java.util.stream.LongStream;

import static org.assertj.core.api.Assertions.assertThat;

/** Honest miners and x-ray users in made-up worlds, through the same engine the server runs. */
class XraySimulationTest {

    private static final int WIDTH = 224;
    private static final int HEIGHT = 48;
    private static final Rock ROCK = new Rock(type -> type != Material.AIR && type != Material.LAVA);

    /** Deepslate with diamond veins at about vanilla density, caves, and the bait layer on top. */
    private static final class World implements BlockView {
        final Material[] blocks = new Material[WIDTH * HEIGHT * WIDTH];
        final BaitLayers layers;

        World(long seed, int caves) {
            Random random = new Random(seed);
            Arrays.fill(blocks, Material.DEEPSLATE);
            for (int vein = 0; vein < blocks.length / 1500; vein++) {
                int x = 2 + random.nextInt(WIDTH - 4);
                int y = 2 + random.nextInt(HEIGHT - 4);
                int z = 2 + random.nextInt(WIDTH - 4);
                for (int i = 1 + random.nextInt(5); i > 0; i--) {
                    put(x, y, z, Material.DEEPSLATE_DIAMOND_ORE);
                    switch (random.nextInt(3)) {
                        case 0 -> x += random.nextBoolean() ? 1 : -1;
                        case 1 -> y += random.nextBoolean() ? 1 : -1;
                        default -> z += random.nextBoolean() ? 1 : -1;
                    }
                }
            }
            for (int cave = 0; cave < caves; cave++) {
                double x = random.nextInt(WIDTH);
                double y = 6 + random.nextInt(HEIGHT - 12);
                double z = random.nextInt(WIDTH);
                double yaw = random.nextDouble() * 6.28;
                for (int step = 0; step < 90; step++) {
                    hollow((int) x, (int) y, (int) z, 2 + random.nextInt(2));
                    yaw += random.nextGaussian() * 0.25;
                    x += Math.cos(yaw) * 1.5;
                    z += Math.sin(yaw) * 1.5;
                    y = Math.clamp(y + random.nextGaussian() * 0.5, 5, HEIGHT - 6);
                }
            }
            layers = new BaitLayers(new byte[]{(byte) seed, 7}, new UUID(seed, 1), Environment.NORMAL, -1, 15);
        }

        private void hollow(int cx, int cy, int cz, int radius) {
            for (int dx = -radius; dx <= radius; dx++) {
                for (int dy = -radius; dy <= radius; dy++) {
                    for (int dz = -radius; dz <= radius; dz++) {
                        if (dx * dx + dy * dy + dz * dz <= radius * radius) {
                            put(cx + dx, cy + dy, cz + dz, cy + dy < 8 ? Material.LAVA : Material.AIR);
                        }
                    }
                }
            }
        }

        private static boolean inside(int x, int y, int z) {
            return x > 0 && y > 0 && z > 0 && x < WIDTH - 1 && y < HEIGHT - 1 && z < WIDTH - 1;
        }

        void put(int x, int y, int z, Material type) {
            if (inside(x, y, z)) {
                blocks[(x * HEIGHT + y) * WIDTH + z] = type;
            }
        }

        @Override
        public Material at(int x, int y, int z) {
            return inside(x, y, z) ? blocks[(x * HEIGHT + y) * WIDTH + z] : x < 0 || z < 0 || x >= WIDTH || z >= WIDTH ? null : Material.BEDROCK;
        }
    }

    private static final class Player {
        final World world;
        final int distance;
        final Miner miner = new Miner();
        final MiningRecord record = new MiningRecord("Somebody", 0);
        final XrayEngine engine = new XrayEngine(ROCK, EnumSet.of(OreKind.DIAMOND, OreKind.ANCIENT_DEBRIS));
        int mined;
        double worst;
        int x = WIDTH / 2;
        int y = 7;
        int z = WIDTH / 2;

        Player(World world, int distance) {
            this.world = world;
            this.distance = distance;
            for (int cx = 0; cx < WIDTH / 16; cx++) {
                for (int cz = 0; cz < WIDTH / 16; cz++) {
                    miner.lay(cx, cz, world.layers.shownIn(cx, cz).stream().filter(vein -> vein.fits(world, ROCK, distance)).toList());
                }
            }
        }

        void dig(int bx, int by, int bz) {
            Material type = world.at(bx, by, bz);
            if (type == null || type == Material.BEDROCK || ROCK.open(type)) {
                return;
            }
            engine.dug(world, world.layers, miner, record, "world", bx, by, bz, x + 0.5, y + 1.6, z + 0.5, distance, mined);
            world.put(bx, by, bz, Material.AIR);
            mined++;
            worst = Math.max(worst, record.score());
        }

        void stand(int nx, int ny, int nz) {
            dig(nx, ny, nz);
            dig(nx, ny + 1, nz);
            x = nx;
            y = ny;
            z = nz;
        }

        /** Whatever ore is exposed close by gets mined, as anybody would. */
        void lootWalls() {
            for (int pass = 0; pass < 3; pass++) {
                for (int dx = -3; dx <= 3; dx++) {
                    for (int dy = -2; dy <= 3; dy++) {
                        for (int dz = -3; dz <= 3; dz++) {
                            if (world.at(x + dx, y + dy, z + dz) == Material.DEEPSLATE_DIAMOND_ORE && exposed(x + dx, y + dy, z + dz)) {
                                dig(x + dx, y + dy, z + dz);
                            }
                        }
                    }
                }
            }
        }

        private boolean exposed(int bx, int by, int bz) {
            return ROCK.open(world.at(bx + 1, by, bz)) || ROCK.open(world.at(bx - 1, by, bz)) || ROCK.open(world.at(bx, by + 1, bz))
                    || ROCK.open(world.at(bx, by - 1, bz)) || ROCK.open(world.at(bx, by, bz + 1)) || ROCK.open(world.at(bx, by, bz - 1));
        }

        void branchMine(int spacing) {
            for (int row = 20; row < WIDTH - 20; row += spacing) {
                for (int i = 20; i < WIDTH - 20; i++) {
                    stand(row / spacing % 2 == 0 ? i : WIDTH - 1 - i, y, row);
                    lootWalls();
                }
                for (int step = 1; step < spacing; step++) {
                    stand(x, y, row + step);
                }
            }
        }

        void wander(int blocks, Random random) {
            int dx = 1;
            int dz = 0;
            while (mined < blocks) {
                if (random.nextInt(9) == 0) {
                    boolean swap = random.nextBoolean();
                    int turn = random.nextBoolean() ? 1 : -1;
                    int old = dx;
                    dx = swap ? dz * turn : dx;
                    dz = swap ? old * turn : dz;
                }
                if (!World.inside(x + dx * 20, y, z + dz * 20)) {
                    dx = -dx;
                    dz = -dz;
                }
                int before = mined;
                stand(x + dx, Math.clamp(y + (random.nextInt(12) == 0 ? random.nextInt(3) - 1 : 0), 3, HEIGHT - 5), z + dz);
                lootWalls();
                if (mined == before && random.nextInt(40) == 0) {
                    dx = random.nextBoolean() ? 1 : -1;
                    dz = 0;
                }
            }
        }

        /** Nearest diamond an x-ray shows, real or bait. */
        private int[] target(int radius) {
            int[] best = null;
            int bestSteps = Integer.MAX_VALUE;
            for (int bx = x - radius; bx <= x + radius; bx++) {
                for (int by = Math.max(2, y - 8); by <= Math.min(HEIGHT - 4, y + 8); by++) {
                    for (int bz = z - radius; bz <= z + radius; bz++) {
                        if (world.at(bx, by, bz) == Material.DEEPSLATE_DIAMOND_ORE || miner.fakeAt(bx, by, bz) != null) {
                            int steps = Math.abs(bx - x) + Math.abs(by - y) + Math.abs(bz - z);
                            if (steps < bestSteps) {
                                bestSteps = steps;
                                best = new int[]{bx, by, bz};
                            }
                        }
                    }
                }
            }
            return best;
        }

        void xray(int blocks, int radius) {
            while (mined < blocks) {
                int[] at = target(radius);
                if (at == null) {
                    return;
                }
                while (x != at[0] || y != at[1] || z != at[2]) {
                    if (miner.fakeAt(at[0], at[1], at[2]) == null && world.at(at[0], at[1], at[2]) == Material.DEEPSLATE) {
                        break;
                    }
                    stand(x == at[0] ? x : x + Integer.signum(at[0] - x), x == at[0] && z == at[2] ? y + Integer.signum(at[1] - y) : y,
                            x != at[0] || z == at[2] ? z : z + Integer.signum(at[2] - z));
                }
                lootWalls();
            }
        }
    }

    private static Player honest(long seed) {
        Player player = new Player(new World(seed, seed % 3 == 0 ? 0 : 40), seed % 2 == 0 ? 1 : 4);
        if (seed % 4 < 2) {
            player.branchMine(3 + (int) (seed % 3));
        } else {
            player.wander(6000, new Random(seed));
        }
        assertThat(player.mined).isGreaterThan(4000);
        return player;
    }

    @Test
    @DisplayName("honest miners stay far below a report, and every control is a fair one")
    void honest() {
        List<Player> players = LongStream.rangeClosed(1, 60).parallel().mapToObj(XraySimulationTest::honest).toList();

        double worst = players.stream().mapToDouble(player -> player.worst).max().orElseThrow();
        long above3 = players.stream().filter(player -> player.worst >= 3).count();
        double[] sum = new double[6];
        for (Player player : players) {
            MiningRecord.Summary is = player.record.summary();
            double[] counts = {is.baits(), is.expectedBaits(), is.veins(), is.expectedVeins(), is.turnsToward(), is.turns()};
            Arrays.setAll(sum, i -> sum[i] + counts[i]);
        }
        System.out.printf("honest: worst %.2f, %d of %d ever at 3; baits %.0f of %.0f, veins %.0f of %.0f, turns %.0f of %.0f%n",
                worst, above3, players.size(), sum[0], sum[1], sum[2], sum[3], sum[4], sum[5]);
        assertThat(worst).isLessThan(5);
        assertThat(above3).isLessThanOrEqualTo(6);
        assertThat(sum[0] / sum[1]).as("baits against chance").isBetween(0.85, 1.15);
        assertThat(sum[2] / sum[3]).as("veins against chance, a fifth in the miner's favour").isBetween(0.65, 1.0);
        assertThat(sum[4] / sum[5]).as("turns toward ore").isBetween(0.45, 0.55);
    }

    @ParameterizedTest(name = "at sight distance {0}")
    @ValueSource(ints = {1, 4})
    @DisplayName("an x-ray user is caught within a few hundred blocks")
    void xray(int distance) {
        var blocks = LongStream.rangeClosed(1, 20).parallel().mapToInt(seed -> {
            Player player = new Player(new World(seed, 30), distance);
            for (int step = 0; player.record.score() < 6 && player.mined < 2000 && step < 400; step++) {
                player.xray(player.mined + 10, 24);
            }
            assertThat(player.record.score()).as("seed %d: %s", seed, player.record.summary()).isGreaterThanOrEqualTo(6);
            return player.mined;
        }).summaryStatistics();
        System.out.printf("x-ray at distance %d: caught after %.0f blocks on average, %d at most%n", distance, blocks.getAverage(), blocks.getMax());
        assertThat(blocks.getMax()).isLessThan(1000);
    }

    @Test
    @DisplayName("somebody honest for 6000 blocks who then switches an x-ray on is caught just the same")
    void toggled() {
        Player player = new Player(new World(77, 30), 1);
        player.wander(6000, new Random(5));
        int from = player.mined;
        player.xray(from + 800, 24);
        assertThat(player.record.score()).isGreaterThanOrEqualTo(6);
    }
}
