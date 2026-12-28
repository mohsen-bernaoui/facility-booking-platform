package io.github.mohsenbernaoui.booking.booking;

import io.github.mohsenbernaoui.booking.noshow.NoShowRisk;
import io.github.mohsenbernaoui.booking.audit.AuditAction;
import io.github.mohsenbernaoui.booking.audit.AuditLog;
import io.github.mohsenbernaoui.booking.resource.ResourceRepository;
import io.github.mohsenbernaoui.booking.resource.ResourceType;
import io.github.mohsenbernaoui.booking.resource.ResourceView;
import io.github.mohsenbernaoui.booking.security.CurrentUser;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.ErrorResponseException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class BookingService {

    private static final int PAGE_SIZE = 20;
    /** Who the audit log names when the system acts on its own. */
    private static final CurrentUser SYSTEM = new CurrentUser("system", "system", "Automatic release", true);
    private static final Duration WIDEST_WINDOW = Duration.ofDays(7);
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");
    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("d MMM uuuu HH:mm", Locale.US);

    private final BookingRepository bookings;
    private final ResourceRepository resources;
    private final AuditLog audit;
    private final Clock clock;
    private final WaitlistService waitlist;
    private final NoShowRisk noShows;

    public BookingService(BookingRepository bookings, ResourceRepository resources, AuditLog audit, Clock clock,
            WaitlistService waitlist, NoShowRisk noShows) {
        this.noShows = noShows;
        this.bookings = bookings;
        this.resources = resources;
        this.audit = audit;
        this.clock = clock;
        this.waitlist = waitlist;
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

    /**
     * Books one slot, or the same slot for several weeks. A series is all or nothing.
     *
     * @param zone the organiser's time zone, so "every Monday at 10:00" stays at 10:00 across a clock change
     */
    @Transactional
    public BookingViews.Booking book(Long resourceId, String title, Instant startsAt, Instant endsAt, int weeks,
            ZoneId zone, CurrentUser organiser) {
        boolean capped = !organiser.managesBookings();
        if (capped) {
            bookings.lockOrganiser(organiser.id());
        }
        var resource = resources.lockForBooking(resourceId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "That resource does not exist."));
        Instant now = clock.instant();
        if (capped) {
            requireRoomUnderTheCap(organiser, weeks, now);
        }
        // The screen works in minutes; storing seconds would make neighbouring slots overlap by accident.
        Instant first = startsAt.truncatedTo(ChronoUnit.MINUTES);
        Duration length = Duration.between(first, endsAt.truncatedTo(ChronoUnit.MINUTES));
        UUID series = weeks > 1 ? UUID.randomUUID() : null;
        var wanted = new ArrayList<Booking>();
        for (int week = 0; week < weeks; week++) {
            Instant start = week == 0 ? first : first.atZone(zone).plusWeeks(week).toInstant();
            wanted.add(Booking.make(resource, organiser, title, start, start.plus(length), now).inSeries(series));
        }
        if (series != null) {
            requireAllFree(resourceId, wanted);
        }
        for (Booking booking : wanted) {
            bookings.saveAndFlush(booking);
            audit.record(organiser, AuditAction.BOOKING_CREATED, label(booking));
        }
        return BookingViews.Booking.of(wanted.get(0), organiser, now);
    }

    private void requireRoomUnderTheCap(CurrentUser organiser, int adding, Instant now) {
        long upcoming = bookings.countByOrganiserIdAndStatusAndEndsAtAfter(organiser.id(), BookingStatus.CONFIRMED, now);
        if (upcoming >= Booking.MOST_UPCOMING) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "You already have " + Booking.MOST_UPCOMING
                    + " upcoming bookings. Cancel one to book another.");
        }
        if (upcoming + adding > Booking.MOST_UPCOMING) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "That would take you past " + Booking.MOST_UPCOMING
                    + " upcoming bookings. Choose fewer weeks.");
        }
    }

    /** The resource is locked, so nobody can take a week between this check and the save. */
    private void requireAllFree(Long resourceId, List<Booking> wanted) {
        var taken = wanted.stream()
                .filter(b -> bookings.isTaken(resourceId, b.getStartsAt(), b.getEndsAt()))
                .map(Booking::getStartsAt)
                .toList();
        if (taken.isEmpty()) {
            return;
        }
        var problem = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT,
                "Some of those weeks are already booked, so nothing was booked.");
        problem.setProperty("clashes", taken);
        throw new ErrorResponseException(HttpStatus.CONFLICT, problem, null);
    }

    @Transactional
    public BookingViews.Booking checkIn(Long id, CurrentUser by) {
        var booking = locked(id);
        Instant now = clock.instant();
        if (booking.checkIn(by, now)) {
            audit.record(by, AuditAction.BOOKING_CHECKED_IN, label(booking));
        }
        return BookingViews.Booking.of(booking, by, now);
    }

    /** Cancels this occurrence and the later ones. */
    @Transactional
    public BookingViews.Booking cancelSeries(Long id, CurrentUser by) {
        var booking = locked(id);
        Instant now = clock.instant();
        // Also the permission check: every booking of a series has the same organiser.
        booking.cancel(by, now);
        audit.record(by, AuditAction.BOOKING_CANCELLED, label(booking));
        var freed = new ArrayList<>(List.of(booking));
        if (booking.getSeriesId() != null) {
            for (Booking later : bookings.lockSeries(booking.getSeriesId(), booking.getStartsAt(), now)) {
                // The first one is already cancelled in memory and may still be listed.
                if (!later.getId().equals(booking.getId())) {
                    later.cancel(by, now);
                    audit.record(by, AuditAction.BOOKING_CANCELLED, label(later));
                    freed.add(later);
                }
            }
        }
        handOn(freed);
        return BookingViews.Booking.of(booking, by, now);
    }

    /** Gives back the slots of people who did not turn up. */
    @Scheduled(initialDelayString = "${booking.release-interval:30s}",
            fixedDelayString = "${booking.release-interval:30s}")
    @Transactional
    public void releaseNoShows() {
        Instant cutoff = clock.instant().minus(Booking.CHECK_IN_CLOSES_AFTER);
        // Resources first, in a fixed order, then their bookings (see locked()).
        bookings.resourcesOverdueForCheckIn(cutoff).forEach(resources::lockForBooking);
        var released = bookings.lockOverdueForCheckIn(cutoff);
        for (Booking booking : released) {
            booking.release();
            audit.record(SYSTEM, AuditAction.BOOKING_RELEASED, label(booking));
        }
        handOn(released);
    }

    /** The booking as a calendar file, for the organiser and managers: it contains the title. */
    @Transactional(readOnly = true)
    public String calendar(Long id, CurrentUser reader) {
        var booking = bookings.findById(id).orElseThrow(BookingService::noSuchBooking);
        if (!reader.managesBookings() && !booking.isOrganisedBy(reader)) {
            throw new AccessDeniedException("Only the organiser or a manager can download this booking.");
        }
        return CalendarFile.of(booking);
    }

    /**
     * Locks the resource, then the booking: the same order as book(), so a cancellation that hands its slot on
     * cannot deadlock with someone booking that resource at the same moment.
     */
    private Booking locked(Long id) {
        resources.lockForBooking(bookings.resourceIdOf(id).orElseThrow(BookingService::noSuchBooking));
        return bookings.lockById(id).orElseThrow(BookingService::noSuchBooking);
    }

    /** Offers slots that have just come free to the waiting list. */
    private void handOn(List<Booking> freed) {
        bookings.flush();
        for (Booking booking : freed) {
            waitlist.promote(booking.getResource().getId(), booking.getStartsAt(), booking.getEndsAt());
        }
    }

    private static ResponseStatusException noSuchBooking() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "That booking does not exist.");
    }

    @Transactional
    public BookingViews.Booking cancel(Long id, CurrentUser by) {
        var booking = locked(id);
        Instant now = clock.instant();
        booking.cancel(by, now);
        audit.record(by, AuditAction.BOOKING_CANCELLED, label(booking));
        handOn(List.of(booking));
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
        var views = found.map(b -> {
            var view = BookingViews.Booking.of(b, reader, now);
            // Only the organiser is asked, so nobody sees how likely a colleague is to stay away.
            return !past && b.isOrganisedBy(reader) && noShows.worthReminding(b, now) ? view.withReminder() : view;
        });
        return new BookingViews.Page(views.getContent(), index, PAGE_SIZE, found.getTotalElements());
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
