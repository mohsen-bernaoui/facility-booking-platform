package io.github.mohsenbernaoui.booking.booking;

import io.github.mohsenbernaoui.booking.audit.AuditAction;
import io.github.mohsenbernaoui.booking.audit.AuditLog;
import io.github.mohsenbernaoui.booking.resource.ResourceRepository;
import io.github.mohsenbernaoui.booking.security.CurrentUser;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Locale;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/** A queue for taken slots. Whoever has waited longest is booked the moment their time comes free. */
@Service
public class WaitlistService {

    static final int MOST_WAITING = 10;
    /** Who the audit log names for a booking made from the list. */
    private static final CurrentUser SYSTEM = new CurrentUser("system", "system", "Waiting list", true);
    private static final DateTimeFormatter WHEN =
            DateTimeFormatter.ofPattern("d MMM uuuu HH:mm 'UTC'", Locale.US).withZone(ZoneOffset.UTC);

    public record Entry(Long id, Long resourceId, String resource, String title, Instant startsAt, Instant endsAt) {
        static Entry of(WaitlistEntry e) {
            return new Entry(e.id, e.resource.getId(), e.resource.getName(), e.title, e.startsAt, e.endsAt);
        }
    }

    private final WaitlistRepository waiting;
    private final BookingRepository bookings;
    private final ResourceRepository resources;
    private final AuditLog audit;
    private final Clock clock;

    public WaitlistService(WaitlistRepository waiting, BookingRepository bookings, ResourceRepository resources,
            AuditLog audit, Clock clock) {
        this.waiting = waiting;
        this.bookings = bookings;
        this.resources = resources;
        this.audit = audit;
        this.clock = clock;
    }

    @Transactional
    public Entry join(Long resourceId, String title, Instant startsAt, Instant endsAt, CurrentUser user) {
        var resource = resources.lockForBooking(resourceId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "That resource does not exist."));
        Instant now = clock.instant();
        // Built by the same rules as a booking, so everything on the list can be booked.
        var wanted = Booking.make(resource, user, title, startsAt.truncatedTo(ChronoUnit.MINUTES),
                endsAt.truncatedTo(ChronoUnit.MINUTES), now);
        if (!bookings.isTaken(resourceId, wanted.getStartsAt(), wanted.getEndsAt())) {
            throw conflict("That time is free. Book it instead.");
        }
        // Otherwise cancelling it would book them straight back in.
        if (bookings.existsByResourceIdAndOrganiserIdAndStatusAndStartsAtBeforeAndEndsAtAfter(resourceId, user.id(),
                BookingStatus.CONFIRMED, wanted.getEndsAt(), wanted.getStartsAt())) {
            throw conflict("You already hold part of that time.");
        }
        if (waiting.existsByResourceIdAndOrganiserIdAndStartsAtAndEndsAt(resourceId, user.id(), wanted.getStartsAt(),
                wanted.getEndsAt())) {
            throw conflict("You are already on the waiting list for that time.");
        }
        if (waiting.findByOrganiserIdAndEndsAtAfterOrderByStartsAt(user.id(), now).size() >= MOST_WAITING) {
            throw conflict("You are already waiting for " + MOST_WAITING + " times. Leave one first.");
        }
        var entry = waiting.save(WaitlistEntry.of(wanted, user, now));
        audit.record(user, AuditAction.WAITLIST_JOINED, label(entry));
        return Entry.of(entry);
    }

    @Transactional(readOnly = true)
    public List<Entry> mine(CurrentUser user) {
        return waiting.findByOrganiserIdAndEndsAtAfterOrderByStartsAt(user.id(), clock.instant()).stream()
                .map(Entry::of)
                .toList();
    }

    @Transactional
    public void leave(Long id, CurrentUser by) {
        var entry = waiting.findById(id).orElseThrow(
                () -> new ResponseStatusException(HttpStatus.NOT_FOUND, "You are no longer on that waiting list."));
        if (!by.managesBookings() && !entry.organiserId.equals(by.id())) {
            throw new AccessDeniedException("That is someone else's place on the waiting list.");
        }
        audit.record(by, AuditAction.WAITLIST_LEFT, label(entry));
        waiting.delete(entry);
    }

    /**
     * Hands a slot that has just come free to those waiting for it. Runs inside the caller's transaction, which
     * already holds the resource's lock and has flushed the cancellation.
     */
    void promote(Long resourceId, Instant from, Instant to) {
        Instant now = clock.instant();
        for (WaitlistEntry entry : waiting.lockWaitingFor(resourceId, from, to, now)) {
            // Someone who waited for a slot that has already begun gets the rest of it.
            Instant thisMinute = now.truncatedTo(ChronoUnit.MINUTES);
            Instant start = entry.startsAt.isBefore(thisMinute) ? thisMinute : entry.startsAt;
            if (!entry.resource.isActive()
                    || Duration.between(start, entry.endsAt).compareTo(Booking.SHORTEST) < 0
                    || bookings.isTaken(resourceId, start, entry.endsAt)
                    || overTheirLimit(entry, now)) {
                continue;
            }
            var booking = bookings.saveAndFlush(
                    Booking.make(entry.resource, entry.organiser(), entry.title, start, entry.endsAt, now));
            audit.record(SYSTEM, AuditAction.BOOKING_FROM_WAITLIST, "Booking #" + booking.getId() + ": " + label(entry));
            waiting.delete(entry);
        }
    }

    /** Never waits for the person's lock: book() takes it before the resource's, so waiting here could deadlock. */
    private boolean overTheirLimit(WaitlistEntry entry, Instant now) {
        return entry.capped && (!bookings.tryLockOrganiser(entry.organiserId)
                || bookings.countByOrganiserIdAndStatusAndEndsAtAfter(entry.organiserId, BookingStatus.CONFIRMED, now)
                        >= Booking.MOST_UPCOMING);
    }

    private static String label(WaitlistEntry entry) {
        return entry.resource.getName() + ", " + WHEN.format(entry.startsAt) + ", for " + entry.organiserName;
    }

    private static ResponseStatusException conflict(String message) {
        return new ResponseStatusException(HttpStatus.CONFLICT, message);
    }
}
