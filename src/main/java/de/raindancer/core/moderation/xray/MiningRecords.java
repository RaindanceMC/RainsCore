package de.raindancer.core.moderation.xray;

import de.raindancer.core.data.sql.Database;
import de.raindancer.core.data.sql.Schema;
import de.raindancer.core.platform.log.Log;
import de.raindancer.core.platform.log.LogChannel;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;

/** Everybody's {@link MiningRecord}: in memory while they play, in the database always. */
public final class MiningRecords {

    public static final String NAME = "mining";
    public static final Schema SCHEMA = Schema.of("""
            CREATE TABLE mining_record (
                player  TEXT    NOT NULL PRIMARY KEY,
                name    TEXT    NOT NULL,
                score   REAL    NOT NULL,
                updated INTEGER NOT NULL,
                data    TEXT    NOT NULL
            )""",
            "CREATE INDEX mining_record_score ON mining_record (score)");

    private static final LogChannel log = Log.of("xray");

    public record Suspect(UUID id, String name, double score, long updatedMillis) {
    }

    private final Database database;
    private final LongSupplier clock;
    private final Map<UUID, MiningRecord> live = new ConcurrentHashMap<>();

    public MiningRecords(Database database, LongSupplier clock) {
        this.database = database;
        this.clock = clock;
    }

    /** Somebody is joining. Reads the database: off the server's threads. */
    public void load(UUID player, String name) {
        live.computeIfAbsent(player, id -> read(id).map(kept -> kept.renamed(name))
                .orElseGet(() -> new MiningRecord(name, clock.getAsLong())));
    }

    /** The record of somebody playing here, or null. */
    public MiningRecord live(UUID player) {
        return live.get(player);
    }

    /** Anybody's record. Reads the database: off the server's threads. */
    public Optional<MiningRecord> find(UUID player) {
        MiningRecord here = live.get(player);
        return here != null ? Optional.of(here) : read(player);
    }

    /** Somebody left. Writes the database: off the server's threads. */
    public void release(UUID player) {
        MiningRecord record = live.get(player);
        if (record != null && save(player, record)) {
            live.remove(player, record);
        }
    }

    public void saveAll() {
        live.forEach(this::save);
    }

    /** Everybody with at least this score, strongest first. Reads the database: off the server's threads. */
    public List<Suspect> suspects(double atLeast, int limit) {
        Map<UUID, Suspect> found = new HashMap<>();
        database.read(connection -> {
            try (PreparedStatement query = connection.prepareStatement(
                    "SELECT player, name, score, updated FROM mining_record WHERE score >= ? ORDER BY score DESC LIMIT ?")) {
                query.setDouble(1, atLeast);
                query.setInt(2, limit + live.size());
                try (ResultSet rows = query.executeQuery()) {
                    while (rows.next()) {
                        UUID id = UUID.fromString(rows.getString(1));
                        found.put(id, new Suspect(id, rows.getString(2), rows.getDouble(3), rows.getLong(4)));
                    }
                }
            }
            return found;
        });
        live.forEach((id, record) -> {
            MiningRecord.Summary now = record.summary();
            if (now.score() >= atLeast) {
                found.put(id, new Suspect(id, record.name(), now.score(), now.updatedMillis()));
            } else {
                found.remove(id);
            }
        });
        List<Suspect> sorted = new ArrayList<>(found.values());
        sorted.sort(Comparator.comparingDouble(Suspect::score).reversed());
        return sorted.size() > limit ? List.copyOf(sorted.subList(0, limit)) : sorted;
    }

    /** Starts somebody's evidence over, online or not. Uses the database: off the server's threads. */
    public void measureAfresh(UUID player) {
        find(player).ifPresent(record -> {
            record.measureAfresh(clock.getAsLong());
            save(player, record);
        });
    }

    /** Deletes what has not been added to since: how somebody mines is personal data and has a keeping time. */
    public void forgetBefore(long millis) {
        database.write(connection -> {
            try (PreparedStatement delete = connection.prepareStatement("DELETE FROM mining_record WHERE updated < ?")) {
                delete.setLong(1, millis);
                delete.executeUpdate();
            }
        });
    }

    private Optional<MiningRecord> read(UUID player) {
        return database.read(connection -> {
            try (PreparedStatement query = connection.prepareStatement("SELECT name, data FROM mining_record WHERE player = ?")) {
                query.setString(1, player.toString());
                try (ResultSet row = query.executeQuery()) {
                    return row.next() ? MiningRecord.decode(row.getString(1), row.getString(2)) : null;
                }
            } catch (IllegalArgumentException unreadable) {
                log.warn("The mining record of {} could not be read and starts over: {}", player, unreadable.getMessage());
                return null;
            }
        });
    }

    private boolean save(UUID player, MiningRecord record) {
        MiningRecord.Saved state = record.ifChanged();
        if (state == null) {
            return true;
        }
        boolean written = database.write(connection -> {
            try (PreparedStatement upsert = connection.prepareStatement("""
                    INSERT INTO mining_record (player, name, score, updated, data) VALUES (?, ?, ?, ?, ?)
                    ON CONFLICT (player) DO UPDATE SET name = excluded.name, score = excluded.score,
                        updated = excluded.updated, data = excluded.data""")) {
                upsert.setString(1, player.toString());
                upsert.setString(2, record.name());
                upsert.setDouble(3, state.score());
                upsert.setLong(4, state.updatedMillis());
                upsert.setString(5, state.data());
                upsert.executeUpdate();
            }
        });
        if (!written) {
            record.changed();
        }
        return written;
    }
}
