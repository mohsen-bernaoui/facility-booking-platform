package io.github.mohsenbernaoui.booking.noshow;

import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Logistic regression on finished bookings: who booked, how far ahead, when, how long, whether it repeats and what
 * kind of thing it is. It answers how likely it is that nobody turns up.
 */
public final class NoShowModel {

    /** A booking as the model sees it. {@code missed} is ignored when asking about one still to come. */
    public record Slot(String organiser, Instant bookedAt, Instant startsAt, Instant endsAt, boolean repeats,
            boolean room, boolean missed) {
    }

    /** Below this there is too little to learn from. */
    static final int ENOUGH_BOOKINGS = 100;
    static final int ENOUGH_OF_EACH = 10;

    private static final int FEATURES = 10;
    private static final int STEPS = 1500;
    private static final double LEARNING_RATE = 0.5;
    private static final double SHRINK = 0.001;
    /** A new organiser counts as average until they have about this many bookings behind them. */
    private static final double PRIOR_BOOKINGS = 5;

    private final double[] weights;
    private final double baseRate;
    private final Map<String, int[]> missedAndTotal;

    private NoShowModel(double[] weights, double baseRate, Map<String, int[]> missedAndTotal) {
        this.weights = weights;
        this.baseRate = baseRate;
        this.missedAndTotal = missedAndTotal;
    }

    /** @param finished past bookings that were attended or missed, oldest start first */
    public static Optional<NoShowModel> fit(List<Slot> finished) {
        long missed = finished.stream().filter(Slot::missed).count();
        if (finished.size() < ENOUGH_BOOKINGS || missed < ENOUGH_OF_EACH || finished.size() - missed < ENOUGH_OF_EACH) {
            return Optional.empty();
        }
        double baseRate = (double) missed / finished.size();
        var history = new HashMap<String, int[]>();
        var rows = new double[finished.size()][];
        for (int i = 0; i < rows.length; i++) {
            Slot slot = finished.get(i);
            // Only what was known before this booking: the organiser's earlier record.
            int[] seen = history.computeIfAbsent(slot.organiser(), organiser -> new int[2]);
            rows[i] = features(slot, seen, baseRate);
            seen[0] += slot.missed() ? 1 : 0;
            seen[1]++;
        }

        var weights = new double[FEATURES];
        weights[0] = Math.log(baseRate / (1 - baseRate));
        var gradient = new double[FEATURES];
        for (int step = 0; step < STEPS; step++) {
            java.util.Arrays.fill(gradient, 0);
            for (int i = 0; i < rows.length; i++) {
                double miss = probability(weights, rows[i]) - (finished.get(i).missed() ? 1 : 0);
                for (int f = 0; f < FEATURES; f++) {
                    gradient[f] += miss * rows[i][f];
                }
            }
            for (int f = 0; f < FEATURES; f++) {
                double penalty = f == 0 ? 0 : SHRINK * weights[f];
                weights[f] -= LEARNING_RATE * (gradient[f] / rows.length + penalty);
            }
        }
        return Optional.of(new NoShowModel(weights, baseRate, history));
    }

    public double risk(Slot slot) {
        return probability(weights, features(slot, missedAndTotal.getOrDefault(slot.organiser(), new int[2]), baseRate));
    }

    /** Clearly likelier than usual to be forgotten, so worth a nudge. */
    public boolean worthReminding(Slot slot) {
        return risk(slot) >= Math.max(0.2, 1.5 * baseRate);
    }

    /** The share of all finished bookings that nobody turned up to. */
    public double baseRate() {
        return baseRate;
    }

    private static double[] features(Slot slot, int[] seen, double baseRate) {
        var start = slot.startsAt().atZone(ZoneOffset.UTC);
        double angle = 2 * Math.PI * (start.getHour() + start.getMinute() / 60.0) / 24;
        double daysAhead = Math.max(0, Duration.between(slot.bookedAt(), slot.startsAt()).toHours() / 24.0);
        double hours = Duration.between(slot.startsAt(), slot.endsAt()).toMinutes() / 60.0;
        return new double[] {
            1,
            (seen[0] + PRIOR_BOOKINGS * baseRate) / (seen[1] + PRIOR_BOOKINGS),
            Math.min(daysAhead, 30) / 30,
            Math.sin(angle),
            Math.cos(angle),
            start.getDayOfWeek() == DayOfWeek.MONDAY ? 1 : 0,
            start.getDayOfWeek() == DayOfWeek.FRIDAY ? 1 : 0,
            Math.min(hours, 8) / 8,
            slot.repeats() ? 1 : 0,
            slot.room() ? 1 : 0,
        };
    }

    private static double probability(double[] weights, double[] features) {
        double score = 0;
        for (int f = 0; f < FEATURES; f++) {
            score += weights[f] * features[f];
        }
        return 1 / (1 + Math.exp(-score));
    }
}
