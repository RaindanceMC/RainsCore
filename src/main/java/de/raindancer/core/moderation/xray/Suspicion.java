package de.raindancer.core.moderation.xray;

import java.util.Arrays;

/**
 * How strongly what somebody did speaks for an x-ray, kept up to date with every event.
 *
 * <p>Each event is one that an honest miner would have had go this way with a known chance. The suspicion is how much
 * likelier the whole run of events is for somebody who favours what only an x-ray shows, over several strengths of
 * favouring, as a power of ten. Each strength starts over whenever it drops below even, so honest months are no
 * credit for the day somebody switches an x-ray on.
 *
 * <p>Unlike a p-value this may be looked at after every single event: an honest miner reaches a score of N about once
 * in 10^N events at the very most, however long they play.
 */
public final class Suspicion {

    private static final double[] STRENGTHS = {2, 6, 20, 60};
    private final double[] logs = new double[STRENGTHS.length];

    /**
     * @param telling whether it went the way an x-ray user would favour
     * @param chance  how likely that was for somebody honest
     */
    void observe(boolean telling, double chance) {
        for (int i = 0; i < logs.length; i++) {
            double even = 1 + chance * (STRENGTHS[i] - 1);
            logs[i] = Math.max(0, logs[i] + Math.log10((telling ? STRENGTHS[i] : 1) / even));
        }
    }

    void fade(double factor) {
        for (int i = 0; i < logs.length; i++) {
            logs[i] *= factor;
        }
    }

    double score() {
        double most = Arrays.stream(logs).max().orElse(0);
        double sum = 0;
        for (double log : logs) {
            sum += Math.pow(10, log - most);
        }
        return Math.max(0, most + Math.log10(sum / logs.length));
    }

    void clear() {
        Arrays.fill(logs, 0);
    }

    double[] logs() {
        return logs.clone();
    }

    void restore(double[] saved) {
        if (saved.length == logs.length) {
            System.arraycopy(saved, 0, logs, 0, logs.length);
        }
    }
}
