package de.raindancer.core.moderation.xray;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class MiningRecordTest {

    @Test
    @DisplayName("a record survives being written and read")
    void roundTrip() {
        MiningRecord record = new MiningRecord("Steve", 1000);
        for (int i = 0; i < 9; i++) {
            record.bait(true);
        }
        record.bait(false);
        record.find(true, 0.1);
        record.turn(true);
        record.step("world", -30_000_000, -64, 29_999_999, MiningRecord.ROCK, 1000);
        record.step("world", 5, 319, -5, OreKind.DIAMOND.ordinal(), 2000);
        record.step("world", 6, 12, -5, MiningRecord.BAIT, 3000);

        MiningRecord read = MiningRecord.decode("Steve", record.encode());

        assertThat(read.summary()).isEqualTo(record.summary());
        assertThat(read.finds()).isEqualTo(record.finds());
        assertThat(read.trail()).isEqualTo(record.trail());
        assertThat(read.trailWorld()).isEqualTo("world");
    }

    @Test
    @DisplayName("the trail keeps the newest steps, the finds outlive a change of world")
    void bounded() {
        MiningRecord record = new MiningRecord("Steve", 0);
        record.step("world", 1, 1, 1, OreKind.DIAMOND.ordinal(), 1);
        for (int i = 0; i < MiningRecord.TRAIL + 10; i++) {
            record.step("nether", i, 10, 0, MiningRecord.ROCK, i);
        }
        assertThat(record.trail()).hasSize(MiningRecord.TRAIL);
        assertThat(record.trail().getFirst().x()).isEqualTo(10);
        assertThat(record.trail().getLast().x()).isEqualTo(MiningRecord.TRAIL + 9);
        assertThat(record.finds()).hasSize(1);
    }

    @Test
    @DisplayName("evidence fades by half in a half-life, and a clock going back changes nothing")
    void fades() {
        MiningRecord record = new MiningRecord("Steve", 0);
        for (int i = 0; i < 8; i++) {
            record.bait(true);
        }
        record.fade(1000, 1000);
        assertThat(record.summary().baits()).isEqualTo(4);
        record.fade(500, 1000);
        assertThat(record.summary().baits()).isEqualTo(4);
    }

    @Test
    @DisplayName("measured afresh, the score is gone and the finds stay to be looked at")
    void afresh() {
        MiningRecord record = new MiningRecord("Steve", 0);
        for (int i = 0; i < 8; i++) {
            record.bait(true);
        }
        record.step("world", 1, 1, 1, MiningRecord.BAIT, 1);
        record.measureAfresh(10);
        assertThat(record.score()).isZero();
        assertThat(record.finds()).hasSize(1);
    }
}
