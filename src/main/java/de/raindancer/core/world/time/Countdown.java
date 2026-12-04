package de.raindancer.core.world.time;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The way to one or more scheduled moments, asked once a second: what is due to be said or shown right now.
 * Pure; a caller turns the beats into chat lines, a boss bar and titles.
 *
 * <p>A beat fires when its moment is crossed between two asks, so a skipped second or a lagging server never says
 * one twice, and a server started late does not catch up on reminders it missed. Keys are whatever the caller
 * counts down to (a dimension, an event).
 */
public final class Countdown<K> {

    public static final List<Duration> REMINDERS = List.of(Duration.ofDays(1), Duration.ofHours(1),
            Duration.ofMinutes(10), Duration.ofMinutes(1));
    public static final Duration BAR = Duration.ofMinutes(10);
    public static final int TITLE_SECONDS = 10;

    public sealed interface Beat<K> permits Reminder, Bar, Tick {
        K key();
    }

    /** A line in chat: it happens in {@code left}. */
    public record Reminder<K>(K key, Duration left) implements Beat<K> {
    }

    /** The boss bar, {@code progress} from 1 (ten minutes to go) to 0. */
    public record Bar<K>(K key, Duration left, float progress) implements Beat<K> {
    }

    /** One of the last ten seconds, as a title. */
    public record Tick<K>(K key, int seconds) implements Beat<K> {
    }

    private final Map<K, Instant> lastAsked = new HashMap<>();

    public synchronized List<Beat<K>> step(Map<K, Instant> moments, Instant now) {
        List<Beat<K>> beats = new ArrayList<>();
        lastAsked.keySet().retainAll(moments.keySet());
        for (Map.Entry<K, Instant> moment : moments.entrySet()) {
            K key = moment.getKey();
            Instant at = moment.getValue();
            Instant before = lastAsked.put(key, now);
            Duration left = Duration.between(now, at);
            if (left.isZero() || left.isNegative()) {
                continue;
            }
            Duration leftBefore = before == null ? null : Duration.between(before, at);
            for (Duration reminder : REMINDERS) {
                if (leftBefore != null && leftBefore.compareTo(reminder) > 0 && left.compareTo(reminder) <= 0) {
                    beats.add(new Reminder<>(key, reminder));
                }
            }
            if (left.compareTo(BAR) <= 0) {
                beats.add(new Bar<>(key, left, (float) left.toMillis() / BAR.toMillis()));
            }
            int seconds = seconds(left);
            if (seconds <= TITLE_SECONDS && (leftBefore == null || seconds(leftBefore) > seconds)) {
                beats.add(new Tick<>(key, seconds));
            }
        }
        return beats;
    }

    /** {@code 9:42}, rounded up so a bar never shows 0:00 before the moment. */
    public static String clock(Duration left) {
        int seconds = seconds(left);
        return (seconds / 60) + ":" + String.format("%02d", seconds % 60);
    }

    private static int seconds(Duration left) {
        return (int) Math.ceil(left.toMillis() / 1000.0);
    }
}
