package io.github.mohsenbernaoui.booking.booking;

import io.github.mohsenbernaoui.booking.resource.Resource;
import io.github.mohsenbernaoui.booking.security.CurrentUser;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.ManyToOne;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.server.ResponseStatusException;

@Entity
public class Booking {

    public static final Duration SHORTEST = Duration.ofMinutes(15);
    public static final Duration LONGEST = Duration.ofHours(8);
    public static final Duration FURTHEST_AHEAD = Duration.ofDays(365);
    /** Per employee. Managers and administrators book on behalf of others, so they have no cap. */
    public static final int MOST_UPCOMING = 50;
    /** Allows for the few seconds between picking "now" and pressing the button. */
    private static final Duration GRACE = Duration.ofMinutes(1);
    public static final Duration CHECK_IN_OPENS_BEFORE = Duration.ofMinutes(10);
    /** A booking with no check-in by this long after its start is released. */
    public static final Duration CHECK_IN_CLOSES_AFTER = Duration.ofMinutes(15);

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @ManyToOne(fetch = FetchType.LAZY)
    private Resource resource;
    private String organiserId;
    private String organiserName;
    private String title;
    private Instant startsAt;
    private Instant endsAt;
    @Enumerated(EnumType.STRING)
    private BookingStatus status;
    private Instant createdAt;
    private Instant checkedInAt;
    private UUID seriesId;

    protected Booking() {
    }

    /** Checks the booking rules. Overlap is checked by the database, which cannot be raced. */
    public static Booking make(Resource resource, CurrentUser organiser, String title, Instant startsAt,
            Instant endsAt, Instant now) {
        if (!endsAt.isAfter(startsAt)) {
            throw refuse("The end time must be after the start time.");
        }
        if (startsAt.isBefore(now.minus(GRACE))) {
            throw refuse("The start time is in the past.");
        }
        if (startsAt.isAfter(now.plus(FURTHEST_AHEAD))) {
            throw refuse("You can book at most a year ahead.");
        }
        if (Duration.between(startsAt, endsAt).compareTo(SHORTEST) < 0) {
            throw refuse("A booking lasts at least 15 minutes.");
        }
        if (Duration.between(startsAt, endsAt).compareTo(LONGEST) > 0) {
            throw refuse("A booking can last at most 8 hours.");
        }
        if (!resource.isActive()) {
            throw refuse(resource.getName() + " can no longer be booked.");
        }
        var booking = new Booking();
        booking.resource = resource;
        booking.organiserId = organiser.id();
        booking.organiserName = organiser.name();
        booking.title = title;
        booking.startsAt = startsAt;
        booking.endsAt = endsAt;
        booking.status = BookingStatus.CONFIRMED;
        booking.createdAt = now;
        return booking;
    }

    public void cancel(CurrentUser by, Instant now) {
        if (!by.managesBookings() && !isOrganisedBy(by)) {
            throw new AccessDeniedException("Only the organiser or a manager can cancel a booking.");
        }
        requireStillOn("This booking is already cancelled.");
        if (hasEnded(now)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "A booking that has ended cannot be cancelled.");
        }
        status = BookingStatus.CANCELLED;
    }

    /** @return false when already checked in, so pressing twice changes nothing */
    public boolean checkIn(CurrentUser by, Instant now) {
        if (!by.managesBookings() && !isOrganisedBy(by)) {
            throw new AccessDeniedException("Only the organiser or a manager can check in.");
        }
        requireStillOn("This booking is cancelled.");
        if (checkedInAt != null) {
            return false;
        }
        if (now.isBefore(startsAt.minus(CHECK_IN_OPENS_BEFORE))) {
            throw conflict("Check-in opens 10 minutes before the start.");
        }
        if (!now.isBefore(startsAt.plus(CHECK_IN_CLOSES_AFTER))) {
            throw conflict("Check-in closed 15 minutes after the start.");
        }
        checkedInAt = now;
        return true;
    }

    public boolean canCheckIn(Instant now) {
        return status == BookingStatus.CONFIRMED && checkedInAt == null
                && !now.isBefore(startsAt.minus(CHECK_IN_OPENS_BEFORE))
                && now.isBefore(startsAt.plus(CHECK_IN_CLOSES_AFTER));
    }

    /** Gives the slot back. The caller has already picked a booking that is overdue for check-in. */
    void release() {
        status = BookingStatus.RELEASED;
    }

    public Booking inSeries(UUID series) {
        seriesId = series;
        return this;
    }

    private void requireStillOn(String ifCancelled) {
        if (status == BookingStatus.CANCELLED) {
            throw conflict(ifCancelled);
        }
        if (status == BookingStatus.RELEASED) {
            throw conflict("This booking was released because nobody checked in.");
        }
    }

    private static ResponseStatusException conflict(String why) {
        return new ResponseStatusException(HttpStatus.CONFLICT, why);
    }

    public boolean isOrganisedBy(CurrentUser user) {
        return organiserId.equals(user.id());
    }

    public boolean hasEnded(Instant now) {
        return !endsAt.isAfter(now);
    }

    private static ResponseStatusException refuse(String why) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, why);
    }

    public Long getId() { return id; }
    public Resource getResource() { return resource; }
    public String getOrganiserId() { return organiserId; }
    public String getOrganiserName() { return organiserName; }
    public boolean isCheckedIn() {
        return checkedInAt != null;
    }

    public UUID getSeriesId() {
        return seriesId;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public String getTitle() { return title; }
    public Instant getStartsAt() { return startsAt; }
    public Instant getEndsAt() { return endsAt; }
    public BookingStatus getStatus() { return status; }
}
