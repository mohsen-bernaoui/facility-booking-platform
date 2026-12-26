package io.github.mohsenbernaoui.booking.booking;

import io.github.mohsenbernaoui.booking.audit.AuditAction;
import io.github.mohsenbernaoui.booking.audit.AuditLog;
import io.github.mohsenbernaoui.booking.resource.ResourceRepository;
import io.github.mohsenbernaoui.booking.resource.ResourceType;
import io.github.mohsenbernaoui.booking.resource.ResourceView;
import io.github.mohsenbernaoui.booking.security.CurrentUser;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class BookingService {

    private static final int PAGE_SIZE = 20;
    private static final Duration WIDEST_WINDOW = Duration.ofDays(7);
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");
    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("d MMM uuuu HH:mm", Locale.US);

    private final BookingRepository bookings;
    private final ResourceRepository resources;
    private final AuditLog audit;
    private final Clock clock;

    public BookingService(BookingRepository bookings, ResourceRepository resources, AuditLog audit, Clock clock) {
        this.bookings = bookings;
        this.resources = resources;
        this.audit = audit;
        this.clock = clock;
    }

    /** Every active resource that matches, each with what is booked on it in the window. */
    @Transactional(readOnly = true)
    public List<BookingViews.Row> schedule(Instant from, Instant to, ResourceType type, int minCapacity, String text,
            CurrentUser reader) {
        if (!to.isAfter(from) || Duration.between(from, to).compareTo(WIDEST_WINDOW) > 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose a window of at most 7 days.");
        }
        Instant now = clock.instant();
        var booked = bookings.findConfirmedBetween(from, to).stream()
                .map(b -> BookingViews.Booking.of(b, reader, now))
                .collect(Collectors.groupingBy(BookingViews.Booking::resourceId));
        String needle = text == null ? "" : text.strip().toLowerCase(Locale.ROOT);
        return resources.findByActiveTrueOrderByName().stream()
                .filter(r -> type == null || r.getType() == type)
                .filter(r -> r.getCapacity() >= minCapacity)
                .filter(r -> (r.getName() + " " + r.getLocation()).toLowerCase(Locale.ROOT).contains(needle))
                .map(r -> new BookingViews.Row(ResourceView.of(r), booked.getOrDefault(r.getId(), List.of())))
                .toList();
    }

    @Transactional
    public BookingViews.Booking book(Long resourceId, String title, Instant startsAt, Instant endsAt,
            CurrentUser organiser) {
        boolean capped = !organiser.managesBookings();
        if (capped) {
            bookings.lockOrganiser(organiser.id());
        }
        var resource = resources.lockForBooking(resourceId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "That resource does not exist."));
        Instant now = clock.instant();
        if (capped && bookings.countByOrganiserIdAndStatusAndEndsAtAfter(organiser.id(), BookingStatus.CONFIRMED,
                now) >= Booking.MOST_UPCOMING) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "You already have " + Booking.MOST_UPCOMING
                    + " upcoming bookings. Cancel one to book another.");
        }
        // The screen works in minutes; storing seconds would make neighbouring slots overlap by accident.
        var booking = Booking.make(resource, organiser, title,
                startsAt.truncatedTo(ChronoUnit.MINUTES), endsAt.truncatedTo(ChronoUnit.MINUTES), now);
        bookings.saveAndFlush(booking);
        audit.record(organiser, AuditAction.BOOKING_CREATED, label(booking));
        return BookingViews.Booking.of(booking, organiser, now);
    }

    @Transactional
    public BookingViews.Booking cancel(Long id, CurrentUser by) {
        var booking = bookings.lockById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "That booking does not exist."));
        Instant now = clock.instant();
        booking.cancel(by, now);
        audit.record(by, AuditAction.BOOKING_CANCELLED, label(booking));
        return BookingViews.Booking.of(booking, by, now);
    }

    /** @param organiserId null for everyone's bookings, which only managers may ask for */
    @Transactional(readOnly = true)
    public BookingViews.Page list(String organiserId, boolean past, int page, CurrentUser reader) {
        Instant now = clock.instant();
        int index = Math.max(0, Math.min(page, Integer.MAX_VALUE / PAGE_SIZE));
        var request = PageRequest.of(index, PAGE_SIZE,
                Sort.by(past ? Sort.Direction.DESC : Sort.Direction.ASC, "startsAt", "id"));
        var found = past
                ? organiserId == null ? bookings.findHistory(now, request)
                        : bookings.findHistoryOf(organiserId, now, request)
                : organiserId == null ? bookings.findByEndsAtAfterAndStatus(now, BookingStatus.CONFIRMED, request)
                        : bookings.findByOrganiserIdAndEndsAtAfterAndStatus(organiserId, now, BookingStatus.CONFIRMED,
                                request);
        return new BookingViews.Page(found.map(b -> BookingViews.Booking.of(b, reader, now)).getContent(), index,
                PAGE_SIZE, found.getTotalElements());
    }

    /** What the audit log keeps, so it spells the time zone out. */
    private static String label(Booking b) {
        var start = b.getStartsAt().atOffset(ZoneOffset.UTC);
        var end = b.getEndsAt().atOffset(ZoneOffset.UTC);
        var until = end.toLocalDate().equals(start.toLocalDate()) ? TIME : DATE_TIME;
        return "Booking #" + b.getId() + ": " + b.getResource().getName() + ", " + DATE_TIME.format(start) + " to "
                + until.format(end) + " UTC, for " + b.getOrganiserName();
    }
}
