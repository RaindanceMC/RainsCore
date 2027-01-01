package de.raindancer.core.moderation.xray;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.Deque;
import java.util.List;
import java.util.zip.DeflaterOutputStream;
import java.util.zip.InflaterInputStream;

/** What is kept about one player's mining: the evidence, which fades with time, and where they dug and found what. */
public final class MiningRecord {

    public static final int TRAIL = 2000;
    public static final int FINDS = 200;
    public static final int ROCK = -1;
    public static final int BAIT = -2;
    private static final int FORMAT = 1;
    /** A little over half, in the miner's favour: branch miners turn toward undug rock a touch more often than not. */
    private static final double TURN_CHANCE = 0.55;

    /** One dug block; {@code kind} is {@link #ROCK}, {@link #BAIT} or an {@link OreKind}'s ordinal. */
    public record Step(int x, int y, int z, int kind) {
    }

    /** A vein or a bait their digging came upon, and when. */
    public record Find(String world, int x, int y, int z, int kind, long atMillis) {

        /** The ore, or null for a bait. */
        public OreKind ore() {
            return kind >= 0 && kind < OreKind.values().length ? OreKind.values()[kind] : null;
        }
    }

    /** The evidence in numbers; each {@code expected} is what somebody honest would have by chance. */
    public record Summary(double score, double baits, double expectedBaits, double veins, double expectedVeins,
                          double turnsToward, double turns, long updatedMillis, long freshFromMillis) {

        public static final Summary NOTHING = new Summary(0, 0, 0, 0, 0, 0, 0, 0, 0);
    }

    /** What goes into the database. */
    record Saved(double score, long updatedMillis, String data) {
    }

    private volatile String name;
    private boolean changed;
    private final Suspicion suspicion = new Suspicion();
    private double baits;
    private double controls;
    private double veins;
    private double expectedVeins;
    private double toward;
    private double away;
    private long updatedMillis;
    private long freshFromMillis;

    private String trailWorld = "";
    private long[] steps = new long[128];
    private byte[] kinds = new byte[128];
    private int oldest;
    private int count;
    private final Deque<Find> finds = new ArrayDeque<>();

    public MiningRecord(String name, long nowMillis) {
        this.name = name;
        this.updatedMillis = nowMillis;
    }

    public String name() {
        return name;
    }

    MiningRecord renamed(String now) {
        name = now;
        return this;
    }

    synchronized void changed() {
        changed = true;
    }

    /** What there is to save since this was last asked, or null. */
    synchronized Saved ifChanged() {
        if (!changed) {
            return null;
        }
        changed = false;
        return new Saved(suspicion.score(), updatedMillis, encode());
    }

    /** They came near a bait vein: a shown one, or a control. */
    synchronized void bait(boolean shown) {
        suspicion.observe(shown, BaitLayers.CHANCE);
        if (shown) {
            baits++;
        } else {
            controls++;
        }
    }

    /** They uncovered a hidden vein themselves, or one of their ghost tunnels did. */
    synchronized void find(boolean themselves, double chance) {
        suspicion.observe(themselves, chance);
        if (themselves) {
            veins++;
        } else {
            expectedVeins += chance / (1 - chance);
        }
    }

    /** They turned toward hidden ore, or toward plain rock just as well hidden. */
    synchronized void turn(boolean towardOre) {
        suspicion.observe(towardOre, TURN_CHANCE);
        if (towardOre) {
            toward++;
        } else {
            away++;
        }
    }

    synchronized void step(String world, int x, int y, int z, int kind, long atMillis) {
        changed = true;
        if (!world.equals(trailWorld)) {
            trailWorld = world;
            oldest = 0;
            count = 0;
        }
        if (count == steps.length && count < TRAIL) {
            int larger = Math.min(TRAIL, 2 * count);
            steps = Arrays.copyOf(steps, larger);
            kinds = Arrays.copyOf(kinds, larger);
        }
        int at = (oldest + count) % steps.length;
        steps[at] = BlockKey.of(x, y, z);
        kinds[at] = (byte) kind;
        if (count < steps.length) {
            count++;
        } else {
            oldest = (oldest + 1) % steps.length;
        }
        if (kind != ROCK) {
            finds.addLast(new Find(world, x, y, z, kind, atMillis));
            if (finds.size() > FINDS) {
                finds.removeFirst();
            }
        }
    }

    /** Lets the evidence wear off for the time since it last did. */
    public synchronized void fade(long nowMillis, double halfLifeMillis) {
        if (nowMillis <= updatedMillis) {
            return;
        }
        if (halfLifeMillis > 0) {
            double factor = Math.pow(0.5, (nowMillis - updatedMillis) / halfLifeMillis);
            suspicion.fade(factor);
            baits *= factor;
            controls *= factor;
            veins *= factor;
            expectedVeins *= factor;
            toward *= factor;
            away *= factor;
        }
        updatedMillis = nowMillis;
    }

    /** Starts the evidence over; trail and finds stay as history. */
    public synchronized void measureAfresh(long nowMillis) {
        suspicion.clear();
        baits = controls = veins = expectedVeins = toward = away = 0;
        updatedMillis = nowMillis;
        freshFromMillis = nowMillis;
        changed = true;
    }

    public synchronized double score() {
        return suspicion.score();
    }

    public synchronized Summary summary() {
        return new Summary(suspicion.score(), baits, controls / BaitLayers.CONTROLS, veins, expectedVeins, toward,
                toward + away, updatedMillis, freshFromMillis);
    }

    public synchronized String trailWorld() {
        return trailWorld;
    }

    /** Oldest first. */
    public synchronized List<Step> trail() {
        List<Step> trail = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            int at = (oldest + i) % steps.length;
            trail.add(new Step(BlockKey.x(steps[at]), BlockKey.y(steps[at]), BlockKey.z(steps[at]), kinds[at]));
        }
        return trail;
    }

    /** Oldest first. */
    public synchronized List<Find> finds() {
        return List.copyOf(finds);
    }

    public synchronized String encode() {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream(1024);
        try (DataOutputStream out = new DataOutputStream(new DeflaterOutputStream(bytes))) {
            out.writeByte(FORMAT);
            double[] logs = suspicion.logs();
            out.writeByte(logs.length);
            for (double log : logs) {
                out.writeDouble(log);
            }
            for (double value : new double[]{baits, controls, veins, expectedVeins, toward, away}) {
                out.writeDouble(value);
            }
            out.writeLong(updatedMillis);
            out.writeLong(freshFromMillis);
            out.writeUTF(trailWorld);
            out.writeInt(count);
            for (int i = 0; i < count; i++) {
                int at = (oldest + i) % steps.length;
                out.writeLong(steps[at]);
                out.writeByte(kinds[at]);
            }
            out.writeInt(finds.size());
            for (Find find : finds) {
                out.writeUTF(find.world());
                out.writeLong(BlockKey.of(find.x(), find.y(), find.z()));
                out.writeByte(find.kind());
                out.writeLong(find.atMillis());
            }
        } catch (IOException impossible) {
            throw new UncheckedIOException(impossible);
        }
        return Base64.getEncoder().encodeToString(bytes.toByteArray());
    }

    /** @throws IllegalArgumentException if this was not written by {@link #encode} */
    public static MiningRecord decode(String name, String encoded) {
        try (DataInputStream in = new DataInputStream(new InflaterInputStream(
                new ByteArrayInputStream(Base64.getDecoder().decode(encoded))))) {
            if (in.readByte() != FORMAT) {
                throw new IllegalArgumentException("a mining record from another version");
            }
            MiningRecord record = new MiningRecord(name, 0);
            double[] logs = new double[in.readByte()];
            for (int i = 0; i < logs.length; i++) {
                logs[i] = in.readDouble();
            }
            record.suspicion.restore(logs);
            record.baits = in.readDouble();
            record.controls = in.readDouble();
            record.veins = in.readDouble();
            record.expectedVeins = in.readDouble();
            record.toward = in.readDouble();
            record.away = in.readDouble();
            record.updatedMillis = in.readLong();
            record.freshFromMillis = in.readLong();
            record.trailWorld = in.readUTF();
            record.count = Math.clamp(in.readInt(), 0, TRAIL);
            record.steps = new long[Math.max(128, record.count)];
            record.kinds = new byte[record.steps.length];
            for (int i = 0; i < record.count; i++) {
                record.steps[i] = in.readLong();
                record.kinds[i] = in.readByte();
            }
            for (int left = Math.clamp(in.readInt(), 0, FINDS); left > 0; left--) {
                String world = in.readUTF();
                long at = in.readLong();
                record.finds.addLast(new Find(world, BlockKey.x(at), BlockKey.y(at), BlockKey.z(at), in.readByte(), in.readLong()));
            }
            return record;
        } catch (IOException broken) {
            throw new IllegalArgumentException("not a mining record", broken);
        }
    }
}
