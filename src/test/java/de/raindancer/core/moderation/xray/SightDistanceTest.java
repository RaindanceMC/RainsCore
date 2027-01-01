package de.raindancer.core.moderation.xray;

import org.bukkit.Material;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;

class SightDistanceTest {

    @ParameterizedTest(name = "{0} a tick at {1} ms is {2}")
    @CsvSource({"0,50,1", "0.05,50,1", "0.05,500,1", "0.05,1100,2", "1,0,3", "1,50,4", "1,125,6", "1,5000,8"})
    void distance(double progress, int ping, int expected) {
        assertThat(SightDistance.of(progress, ping)).isEqualTo(expected);
    }

    @Test
    @DisplayName("dig progress follows vanilla: efficiency 5 netherite on deepslate is not instant, on netherrack it is")
    void progress() {
        assertThat(SightDistance.progress(9 + 26, 0, 1, 3f, true)).isLessThan(1);
        assertThat(SightDistance.progress(9 + 26, 0, 1, 0.4f, true)).isGreaterThan(1);
        assertThat(SightDistance.progress(9, 0, 1, -1f, true)).isZero();
        assertThat(SightDistance.progress(9, 0, 1, 0f, true)).isInfinite();
    }

    @Test
    @DisplayName("sealed means nothing open within so many steps along the axes")
    void sealed() {
        Rock rock = new Rock(type -> type != Material.AIR);
        BlockView view = (x, y, z) -> x == 2 && y == 1 && z == 0 ? Material.AIR : Material.STONE;
        assertThat(SightDistance.sealed(view, rock, 0, 0, 0, 2)).isTrue();
        assertThat(SightDistance.sealed(view, rock, 0, 0, 0, 3)).isFalse();
    }
}
