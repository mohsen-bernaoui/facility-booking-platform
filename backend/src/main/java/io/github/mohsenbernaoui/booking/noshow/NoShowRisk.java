package io.github.mohsenbernaoui.booking.noshow;

import io.github.mohsenbernaoui.booking.booking.Booking;
import io.github.mohsenbernaoui.booking.booking.BookingRepository;
import io.github.mohsenbernaoui.booking.booking.BookingStatus;
import io.github.mohsenbernaoui.booking.resource.ResourceType;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Keeps the no-show model fresh and says which upcoming bookings deserve an early "still coming?". The number itself
 * is never shown to anyone: it is only used to nudge the organiser.
 */
@Component
public class NoShowRisk {

    private static final Duration LEARNS_FROM = Duration.ofDays(365);
    private static final Duration REMINDS_AHEAD = Duration.ofHours(24);

    private final BookingRepository bookings;
    private final Clock clock;
    private volatile NoShowModel model;

    NoShowRisk(BookingRepository bookings, Clock clock) {
        this.bookings = bookings;
        this.clock = clock;
    }

    @Scheduled(initialDelayString = "${booking.risk-first-run:45s}", fixedDelayString = "${booking.risk-interval:10m}")
    @Transactional(readOnly = true)
    public void learn() {
        Instant now = clock.instant();
        var finished = bookings.findOutcomes(now.minus(LEARNS_FROM), now).stream()
                .map(booking -> slot(booking, booking.getStatus() == BookingStatus.RELEASED))
                .toList();
        model = NoShowModel.fit(finished).orElse(null);
    }

    /** Only between a day before the start and the moment check-in opens; after that the check-in banner takes over. */
    public boolean worthReminding(Booking booking, Instant now) {
        NoShowModel current = model;
        return current != null && booking.getStatus() == BookingStatus.CONFIRMED && !booking.isCheckedIn()
                && booking.getStartsAt().isAfter(now) && !booking.canCheckIn(now)
                && booking.getStartsAt().isBefore(now.plus(REMINDS_AHEAD))
                && current.worthReminding(slot(booking, false));
    }

    private static NoShowModel.Slot slot(Booking booking, boolean missed) {
        return new NoShowModel.Slot(booking.getOrganiserId(), booking.getCreatedAt(), booking.getStartsAt(),
                booking.getEndsAt(), booking.getSeriesId() != null,
                booking.getResource().getType() == ResourceType.ROOM, missed);
    }
}
