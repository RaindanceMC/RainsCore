package de.raindancer.core.moderation.xray;

import de.raindancer.core.data.sql.Database;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class MiningRecordsTest {

    private final UUID steve = new UUID(0, 1);
    private final UUID alex = new UUID(0, 2);
    @TempDir
    Path folder;
    private Database database;
    private long now = 1_000_000;
    private MiningRecords records;

    @BeforeEach
    void open() {
        database = Database.open(folder.resolve("mining.db"), MiningRecords.SCHEMA, () -> false);
        records = new MiningRecords(database, () -> now);
    }

    @AfterEach
    void close() {
        database.close();
    }

    private void cheat(UUID who, String name) {
        records.load(who, name);
        for (int i = 0; i < 8; i++) {
            records.live(who).bait(true);
            records.live(who).step("world", i, 1, 1, MiningRecord.BAIT, now);
        }
    }

    @Test
    @DisplayName("evidence is there again after a restart")
    void survives() {
        cheat(steve, "Steve");
        records.release(steve);
        assertThat(records.live(steve)).isNull();

        MiningRecords later = new MiningRecords(database, () -> now);
        later.load(steve, "Steve");
        assertThat(later.live(steve).score()).isGreaterThan(6);
        assertThat(later.live(steve).finds()).hasSize(8);
    }

    @Test
    @DisplayName("suspects come strongest first, online or not, and nobody unremarkable")
    void suspects() {
        cheat(steve, "Steve");
        records.release(steve);
        cheat(alex, "Alex");
        records.live(alex).bait(true);
        records.load(new UUID(0, 3), "Honest");
        records.live(new UUID(0, 3)).step("world", 1, 1, 1, MiningRecord.ROCK, now);
        records.saveAll();

        assertThat(records.suspects(1, 10)).extracting(MiningRecords.Suspect::name).containsExactly("Alex", "Steve");
        assertThat(records.suspects(1, 1)).extracting(MiningRecords.Suspect::name).containsExactly("Alex");
    }

    @Test
    @DisplayName("a live score counts at once, before it is ever saved")
    void liveCounts() {
        cheat(steve, "Steve");
        assertThat(records.suspects(1, 10)).extracting(MiningRecords.Suspect::id).containsExactly(steve);
    }

    @Test
    @DisplayName("somebody offline can be looked up without staying in memory")
    void find() {
        cheat(steve, "Steve");
        records.release(steve);
        assertThat(records.find(steve)).hasValueSatisfying(record -> assertThat(record.name()).isEqualTo("Steve"));
        assertThat(records.live(steve)).isNull();
        assertThat(records.find(alex)).isEmpty();
    }

    @Test
    @DisplayName("what has not been added to for the keeping time is deleted, what is newer stays")
    void forgets() {
        cheat(steve, "Steve");
        records.release(steve);
        now += 1000;
        cheat(alex, "Alex");
        records.release(alex);
        records.forgetBefore(now);
        assertThat(records.find(steve)).isEmpty();
        assertThat(records.find(alex)).isPresent();
    }

    @Test
    @DisplayName("measuring afresh reaches somebody offline too")
    void afreshOffline() {
        cheat(steve, "Steve");
        records.release(steve);
        records.measureAfresh(steve);
        assertThat(records.find(steve).orElseThrow().score()).isZero();
        assertThat(records.suspects(1, 10)).isEmpty();
    }

    @Test
    @DisplayName("nobody who only joined gets a row")
    void nothingToSay() {
        records.load(steve, "Steve");
        records.release(steve);
        assertThat(records.find(steve)).isEmpty();
    }
}
