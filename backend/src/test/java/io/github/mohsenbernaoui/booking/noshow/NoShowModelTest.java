package io.github.mohsenbernaoui.booking.noshow;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;

class NoShowModelTest {

    /**
     * Invented bookings. Forgetting depends on the person, on booking far ahead, on the series habit and on Friday
     * afternoons, which is the kind of thing the model is meant to find.
     */
    private static List<NoShowModel.Slot> invented(int number, long seed) {
        var random = new Random(seed);
        var habit = new double[40];
        for (int i = 0; i < habit.length; i++) {
            habit[i] = random.nextGaussian() * 0.9;
        }
        var slots = new ArrayList<NoShowModel.Slot>();
        Instant monday = Instant.parse("2026-01-05T00:00:00Z");
        for (int i = 0; i < number; i++) {
            int person = random.nextInt(habit.length);
            int day = i * 200 / number;
            Instant start = monday.plus(Duration.ofDays(day)).plus(Duration.ofHours(8 + random.nextInt(10)));
            double daysAhead = Math.min(30, -6 * Math.log(1 - random.nextDouble()));
            boolean repeats = random.nextDouble() < 0.3;
            var at = start.atZone(ZoneOffset.UTC);
            double score = -2.3 + habit[person] + 0.06 * daysAhead + (repeats ? 0.5 : 0)
                    + (at.getDayOfWeek() == DayOfWeek.FRIDAY && at.getHour() >= 14 ? 1.2 : 0);
            boolean missed = random.nextDouble() < 1 / (1 + Math.exp(-score));
            slots.add(new NoShowModel.Slot("person-" + person, start.minusSeconds((long) (daysAhead * 86400)), start,
                    start.plus(Duration.ofMinutes(30 + 30 * random.nextInt(4))), repeats, random.nextDouble() < 0.7,
                    missed));
        }
        return slots;
    }

    @Test
    void ranksForgottenBookingsAboveTheOverallRateAndAboveThePersonsOwnRecord() {
        var all = invented(5000, 2026);
        var past = all.subList(0, 4000);
        var later = all.subList(4000, 5000);
        var model = NoShowModel.fit(past).orElseThrow();

        var record = new HashMap<String, int[]>();
        for (var slot : past) {
            int[] seen = record.computeIfAbsent(slot.organiser(), organiser -> new int[2]);
            seen[0] += slot.missed() ? 1 : 0;
            seen[1]++;
        }
        double modelError = 0, rateError = 0;
        for (var slot : later) {
            double truth = slot.missed() ? 1 : 0;
            modelError += Math.pow(model.risk(slot) - truth, 2);
            rateError += Math.pow(model.baseRate() - truth, 2);
        }
        double modelAuc = auc(later, later.stream().mapToDouble(model::risk).toArray());
        double recordAuc = auc(later, later.stream().mapToDouble(slot -> {
            int[] seen = record.getOrDefault(slot.organiser(), new int[2]);
            return seen[1] == 0 ? model.baseRate() : (double) seen[0] / seen[1];
        }).toArray());
        long reminded = later.stream().filter(model::worthReminding).count();
        long rightly = later.stream().filter(slot -> model.worthReminding(slot) && slot.missed()).count();
        long missed = later.stream().filter(NoShowModel.Slot::missed).count();
        System.out.printf("no-show rate %.1f%%, Brier: model %.4f, overall rate %.4f%n", 100.0 * missed / later.size(),
                modelError / later.size(), rateError / later.size());
        System.out.printf("AUC: model %.3f, person's own record %.3f, overall rate 0.500%n", modelAuc, recordAuc);
        System.out.printf("reminded %d of %d, %d of them would be missed (%.0f%%), catching %.0f%% of no-shows%n",
                reminded, later.size(), rightly, 100.0 * rightly / reminded, 100.0 * rightly / missed);

        assertThat(modelError).isLessThan(rateError);
        assertThat(modelAuc).isGreaterThan(recordAuc).isGreaterThan(0.65);
        assertThat((double) rightly / reminded).isGreaterThan(1.5 * missed / later.size());
    }

    @Test
    void saysNothingWithoutEnoughToLearnFrom() {
        assertThat(NoShowModel.fit(invented(99, 1))).isEmpty();
        var allAttended = invented(500, 1).stream().filter(slot -> !slot.missed()).toList();
        assertThat(NoShowModel.fit(allAttended)).isEmpty();
    }

    /** The chance that a missed booking scores above an attended one, ties counting half. */
    private static double auc(List<NoShowModel.Slot> slots, double[] scores) {
        var order = new Integer[scores.length];
        Arrays.setAll(order, i -> i);
        Arrays.sort(order, Comparator.comparingDouble(i -> scores[i]));
        double ranks = 0;
        long missed = 0;
        for (int from = 0; from < order.length;) {
            int to = from;
            while (to < order.length && scores[order[to]] == scores[order[from]]) {
                to++;
            }
            for (int k = from; k < to; k++) {
                if (slots.get(order[k]).missed()) {
                    ranks += (from + to + 1) / 2.0;
                    missed++;
                }
            }
            from = to;
        }
        return (ranks - missed * (missed + 1) / 2.0) / (missed * (slots.size() - missed));
    }
}
