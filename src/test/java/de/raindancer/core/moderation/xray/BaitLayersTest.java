package de.raindancer.core.moderation.xray;

import org.bukkit.Material;
import org.bukkit.World.Environment;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class BaitLayersTest {

    private static final UUID WORLD = new UUID(1, 2);
    private static final byte[] SECRET = {1, 2, 3, 4};
    private final BaitLayers layers = new BaitLayers(SECRET, WORLD, Environment.NORMAL, -64, 15);

    @Test
    @DisplayName("the same secret lays the same veins, another one different ones")
    void deterministic() {
        assertThat(layers.in(3, -7)).isEqualTo(new BaitLayers(SECRET, WORLD, Environment.NORMAL, -64, 15).in(3, -7));
        assertThat(layers.in(3, -7)).isNotEqualTo(new BaitLayers(new byte[]{9}, WORLD, Environment.NORMAL, -64, 15).in(3, -7));
        assertThat(layers.in(3, -7)).isNotEqualTo(layers.in(-7, 3));
    }

    @Test
    @DisplayName("every layer is equally full, so control veins are a fair comparison")
    void layersAreAlike() {
        int[] veins = new int[BaitLayers.CONTROLS + 1];
        for (int x = 0; x < 120; x++) {
            for (int z = 0; z < 120; z++) {
                for (BaitVein vein : layers.in(x, z)) {
                    veins[vein.layer()]++;
                }
            }
        }
        for (int count : veins) {
            assertThat(count).isBetween((int) (21_600 * 0.97), (int) (21_600 * 1.03));
        }
    }

    @Test
    @DisplayName("the shown layer alone is the same veins as the first of all layers")
    void shownLayer() {
        for (int x = -5; x < 5; x++) {
            assertThat(layers.shownIn(x, 2)).isEqualTo(layers.in(x, 2).stream().filter(BaitVein::shown).toList());
        }
    }

    @Test
    @DisplayName("a vein never leaves its chunk or its height")
    void staysInside() {
        for (int x = -20; x < 20; x++) {
            for (BaitVein vein : layers.in(x, 4)) {
                for (int i = 0; i < vein.size(); i++) {
                    assertThat(vein.blockX(i) >> 4).isEqualTo(x);
                    assertThat(vein.blockZ(i) >> 4).isEqualTo(4);
                    assertThat(vein.blockY(i)).isBetween(-64, 42);
                }
            }
        }
    }

    @Test
    @DisplayName("diamonds deep down, gold above, debris in the nether, nothing in the end")
    void kinds() {
        for (BaitVein vein : layers.in(0, 0)) {
            assertThat(vein.kind()).isEqualTo(vein.y() < 16 ? OreKind.DIAMOND : OreKind.GOLD);
        }
        assertThat(new BaitLayers(SECRET, WORLD, Environment.NETHER, 0, 15).in(0, 0))
                .isNotEmpty().allMatch(vein -> vein.kind() == OreKind.ANCIENT_DEBRIS);
        assertThat(new BaitLayers(SECRET, WORLD, Environment.THE_END, 0, 15).in(0, 0)).isEmpty();
        assertThat(new BaitLayers(SECRET, WORLD, Environment.NORMAL, -64, 0).in(0, 0)).isEmpty();
    }

    @Test
    @DisplayName("a vein fits only in sealed rock that ore of its kind sits in, away from real ore")
    void fits() {
        Rock rock = new Rock(type -> type != Material.AIR);
        BaitVein vein = layers.in(0, 0).stream().filter(one -> one.kind() == OreKind.DIAMOND).findFirst().orElseThrow();
        Map<Long, Material> placed = new HashMap<>();
        BlockView view = (x, y, z) -> placed.getOrDefault(BlockKey.of(x, y, z), Material.DEEPSLATE);
        assertThat(vein.fits(view, rock, 3)).isTrue();

        placed.put(BlockKey.of(vein.x(), vein.y() + 4, vein.z()), Material.AIR);
        assertThat(vein.fits(view, rock, 1)).as("open space four away, sight distance one").isEqualTo(
                SightDistance.sealedAll(view, rock, vein, 1));
        assertThat(vein.fits(view, rock, 4)).isFalse();

        placed.clear();
        placed.put(BlockKey.of(vein.x() + 1, vein.y(), vein.z()), Material.DEEPSLATE_IRON_ORE);
        assertThat(vein.fits(view, rock, 1)).as("real ore touching").isFalse();

        placed.clear();
        placed.put(BlockKey.of(vein.x(), vein.y(), vein.z()), Material.DIRT);
        assertThat(vein.fits(view, rock, 1)).as("not ore's rock").isFalse();
    }

    @Test
    @DisplayName("an unloaded chunk counts as open: no vein is shown against the unknown")
    void unknownIsOpen() {
        Rock rock = new Rock(type -> type != Material.AIR);
        List<BaitVein> veins = layers.in(0, 0);
        assertThat(veins).noneMatch(vein -> vein.fits((x, y, z) -> null, rock, 1));
    }
}
