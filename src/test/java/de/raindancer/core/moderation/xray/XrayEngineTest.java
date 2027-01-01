package de.raindancer.core.moderation.xray;

import org.bukkit.Material;
import org.bukkit.World.Environment;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class XrayEngineTest {

    private final Rock rock = new Rock(type -> type != Material.AIR);
    private final XrayEngine engine = new XrayEngine(rock, EnumSet.of(OreKind.DIAMOND));
    private final BaitLayers layers = new BaitLayers(new byte[]{5}, new UUID(3, 4), Environment.NORMAL, -64, 15);
    private final Map<Long, Material> placed = new HashMap<>();
    private final BlockView view = (x, y, z) -> placed.getOrDefault(BlockKey.of(x, y, z), Material.DEEPSLATE);
    private final Miner miner = new Miner();
    private final MiningRecord record = new MiningRecord("Somebody", 0);
    private BaitVein shown;
    private BaitVein control;

    @BeforeEach
    void veins() {
        shown = layers.in(0, 0).stream().filter(BaitVein::shown).findFirst().orElseThrow();
        control = layers.in(0, 0).stream().filter(vein -> !vein.shown()).findFirst().orElseThrow();
    }

    private List<BaitVein> dig(int x, int y, int z) {
        return engine.dug(view, layers, miner, record, "world", x, y, z, x, y + 2, z, 1, 0);
    }

    private void lay() {
        miner.lay(0, 0, layers.shownIn(0, 0));
    }

    @Test
    @DisplayName("digging next to a bait counts once and takes it back")
    void baitCounts() {
        lay();
        assertThat(dig(shown.x(), shown.y(), shown.z())).contains(shown);
        assertThat(record.summary().baits()).isEqualTo(1);
        assertThat(record.finds()).extracting(MiningRecord.Find::kind).contains(MiningRecord.BAIT);
        assertThat(dig(shown.x(), shown.y(), shown.z())).isEmpty();
        assertThat(record.summary().baits()).isEqualTo(1);
    }

    @Test
    @DisplayName("a bait withdrawn when the dig began still counts when it ends")
    void withdrawnCounts() {
        lay();
        assertThat(miner.withdraw(shown.x(), shown.y(), shown.z(), 1)).contains(shown);
        assertThat(miner.fakeAt(shown.x(), shown.y(), shown.z())).isNull();
        assertThat(dig(shown.x(), shown.y(), shown.z())).isEmpty();
        assertThat(record.summary().baits()).isEqualTo(1);
    }

    @Test
    @DisplayName("a bait somebody else's tunnel opened up does not count")
    void openedByOthers() {
        lay();
        miner.drop(shown);
        dig(shown.x(), shown.y(), shown.z());
        assertThat(record.summary().baits()).isZero();
    }

    @Test
    @DisplayName("a control counts against suspicion, but only where baits were laid as well")
    void controls() {
        dig(control.x(), control.y(), control.z());
        assertThat(record.summary().expectedBaits()).as("no baits sent to this client").isZero();
        lay();
        dig(control.x(), control.y(), control.z());
        assertThat(record.summary().expectedBaits()).isPositive();
    }

    @Test
    @DisplayName("hidden ore is a find once per vein; ore in plain sight is none")
    void finds() {
        placed.put(BlockKey.of(101, 0, 100), Material.DEEPSLATE_DIAMOND_ORE);
        placed.put(BlockKey.of(102, 0, 100), Material.DEEPSLATE_DIAMOND_ORE);
        dig(100, 0, 100);
        placed.put(BlockKey.of(100, 0, 100), Material.AIR);
        dig(101, 0, 100);
        assertThat(record.finds()).hasSize(1);

        for (int x = 300; x < 306; x++) {
            placed.put(BlockKey.of(x, 1, 300), Material.AIR);
            placed.put(BlockKey.of(x, 2, 300), Material.AIR);
        }
        placed.put(BlockKey.of(305, 0, 300), Material.DEEPSLATE_DIAMOND_ORE);
        placed.put(BlockKey.of(305, -1, 300), Material.DEEPSLATE_DIAMOND_ORE);
        engine.dug(view, layers, miner, record, "world", 304, -1, 300, 300.5, 2.6, 300.5, 1, 0);
        assertThat(record.finds()).as("the lower half of a vein seen in the cave floor").hasSize(1);
    }
}
