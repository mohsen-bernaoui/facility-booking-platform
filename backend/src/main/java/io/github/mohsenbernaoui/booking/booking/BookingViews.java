package io.github.mohsenbernaoui.booking.booking;

import io.github.mohsenbernaoui.booking.resource.ResourceView;
import io.github.mohsenbernaoui.booking.security.CurrentUser;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class BookingViews {

    private BookingViews() {
    }

    /** {@code title} is null when the reader may only know that the slot is taken. */
    public record Booking(Long id, Long resourceId, String resource, String title, String organiser, boolean mine,
            Instant startsAt, Instant endsAt, BookingStatus status, boolean canCancel, boolean checkedIn,
            boolean canCheckIn, UUID seriesId, boolean remind) {

        static Booking of(io.github.mohsenbernaoui.booking.booking.Booking b, CurrentUser reader, Instant now) {
            boolean mine = b.isOrganisedBy(reader);
            boolean allowed = mine || reader.managesBookings();
            return new Booking(b.getId(), b.getResource().getId(), b.getResource().getName(),
                    allowed ? b.getTitle() : null, b.getOrganiserName(), mine, b.getStartsAt(), b.getEndsAt(),
                    b.getStatus(), allowed && b.getStatus() == BookingStatus.CONFIRMED && !b.hasEnded(now),
                    b.isCheckedIn(), allowed && b.canCheckIn(now), allowed ? b.getSeriesId() : null, false);
        }

        /** The same booking, marked as one to ask the organiser about ahead of time. */
        Booking withReminder() {
            return new Booking(id, resourceId, resource, title, organiser, mine, startsAt, endsAt, status, canCancel,
                    checkedIn, canCheckIn, seriesId, true);
        }
    }

    public record Row(ResourceView resource, List<Booking> bookings) {
    }

    public record Page(List<Booking> items, int page, int size, long total) {
    }
}
