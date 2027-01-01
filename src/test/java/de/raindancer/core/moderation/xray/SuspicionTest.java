package de.raindancer.core.moderation.xray;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.SplittableRandom;

import static org.assertj.core.api.Assertions.assertThat;

class SuspicionTest {

    @Test
    @DisplayName("nothing observed is no suspicion")
    void empty() {
        assertThat(new Suspicion().score()).isZero();
    }

    @Test
    @DisplayName("hits that should be rare add up fast")
    void rareHits() {
        Suspicion suspicion = new Suspicion();
        for (int i = 0; i < 7; i++) {
            suspicion.observe(true, 1.0 / 16);
        }
        assertThat(suspicion.score()).isGreaterThan(6);
    }

    @Test
    @DisplayName("an event that was certain anyway says nothing")
    void certain() {
        Suspicion suspicion = new Suspicion();
        suspicion.observe(true, 1);
        assertThat(suspicion.score()).isZero();
    }

    @Test
    @DisplayName("months of honest mining do not buy credit for switching an x-ray on")
    void honestyIsNoCredit() {
        Suspicion suspicion = new Suspicion();
        for (int i = 0; i < 5000; i++) {
            suspicion.observe(false, 1.0 / 16);
        }
        for (int i = 0; i < 7; i++) {
            suspicion.observe(true, 1.0 / 16);
        }
        assertThat(suspicion.score()).isGreaterThan(6);
    }

    @Test
    @DisplayName("fading halves the evidence")
    void fades() {
        Suspicion suspicion = new Suspicion();
        for (int i = 0; i < 7; i++) {
            suspicion.observe(true, 1.0 / 16);
        }
        double before = suspicion.score();
        suspicion.fade(0.5);
        assertThat(suspicion.score()).isLessThan(before * 0.6).isPositive();
    }

    @Test
    @DisplayName("somebody honest crosses a score of N no more often than once in 10^N events")
    void falseAlarms() {
        SplittableRandom random = new SplittableRandom(42);
        int events = 4_000_000;
        int alarms = 0;
        Suspicion suspicion = new Suspicion();
        for (int i = 0; i < events; i++) {
            double chance = i % 2 == 0 ? 1.0 / 16 : 0.5;
            suspicion.observe(random.nextDouble() < chance, chance);
            if (suspicion.score() >= 4) {
                alarms++;
                suspicion = new Suspicion();
            }
        }
        assertThat(alarms).isLessThanOrEqualTo(events / 10_000);
    }
}
