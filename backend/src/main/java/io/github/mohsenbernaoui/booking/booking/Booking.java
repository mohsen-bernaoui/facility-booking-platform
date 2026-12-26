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
        if (status == BookingStatus.CANCELLED) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "This booking is already cancelled.");
        }
        if (hasEnded(now)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "A booking that has ended cannot be cancelled.");
        }
        status = BookingStatus.CANCELLED;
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
    public String getOrganiserName() { return organiserName; }
    public String getTitle() { return title; }
    public Instant getStartsAt() { return startsAt; }
    public Instant getEndsAt() { return endsAt; }
    public BookingStatus getStatus() { return status; }
}
