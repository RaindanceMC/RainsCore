package de.raindancer.core.world.time;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class CountdownTest {

    private static final Instant AT = Instant.parse("2026-12-05T17:00:00Z");

    private static List<Countdown.Beat<String>> step(Countdown<String> countdown, Duration before) {
        return countdown.step(Map.of("reset", AT), AT.minus(before));
    }

    @Test
    @DisplayName("a reminder fires once when its moment is crossed, never on the first ask")
    void remindersOnceWhenCrossed() {
        Countdown<String> countdown = new Countdown<>();
        assertThat(step(countdown, Duration.ofHours(25))).isEmpty();
        assertThat(step(countdown, Duration.ofHours(23)))
                .containsExactly(new Countdown.Reminder<>("reset", Duration.ofDays(1)));
        assertThat(step(countdown, Duration.ofHours(22))).isEmpty();

        Countdown<String> lateStart = new Countdown<>();
        assertThat(step(lateStart, Duration.ofMinutes(59))).isEmpty();
    }

    @Test
    @DisplayName("the last ten minutes carry a bar, the last ten seconds a tick each")
    void barAndTicks() {
        Countdown<String> countdown = new Countdown<>();
        step(countdown, Duration.ofSeconds(11));
        List<Countdown.Beat<String>> beats = step(countdown, Duration.ofSeconds(10));
        assertThat(beats).anyMatch(beat -> beat instanceof Countdown.Bar<String> bar && bar.progress() < 0.02f);
        assertThat(beats).contains(new Countdown.Tick<>("reset", 10));
        assertThat(step(countdown, Duration.ofMillis(9_500))).noneMatch(beat -> beat instanceof Countdown.Tick);
    }

    @Test
    @DisplayName("nothing once the moment has passed, and a forgotten key starts fresh")
    void afterwardsNothing() {
        Countdown<String> countdown = new Countdown<>();
        step(countdown, Duration.ofSeconds(2));
        assertThat(countdown.step(Map.of("reset", AT), AT.plusSeconds(1))).isEmpty();
        assertThat(countdown.step(Map.of(), AT.minusSeconds(5))).isEmpty();
    }

    @Test
    @DisplayName("the clock never shows 0:00 before the moment")
    void clockRoundsUp() {
        assertThat(Countdown.clock(Duration.ofMillis(200))).isEqualTo("0:01");
        assertThat(Countdown.clock(Duration.ofSeconds(582))).isEqualTo("9:42");
    }
}
