package io.github.mohsenbernaoui.booking.booking;

import io.github.mohsenbernaoui.booking.resource.Resource;
import io.github.mohsenbernaoui.booking.security.CurrentUser;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.ManyToOne;
import java.time.Instant;

@Entity
class WaitlistEntry {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    Long id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    Resource resource;
    String organiserId;
    String organiserName;
    String title;
    Instant startsAt;
    Instant endsAt;
    boolean capped;
    Instant createdAt;

    static WaitlistEntry of(Booking wanted, CurrentUser user, Instant now) {
        var entry = new WaitlistEntry();
        entry.resource = wanted.getResource();
        entry.organiserId = user.id();
        entry.organiserName = user.name();
        entry.title = wanted.getTitle();
        entry.startsAt = wanted.getStartsAt();
        entry.endsAt = wanted.getEndsAt();
        entry.capped = !user.managesBookings();
        entry.createdAt = now;
        return entry;
    }

    /** Who the booking is made for when the slot frees up. Only the id and name end up on it. */
    CurrentUser organiser() {
        return new CurrentUser(organiserId, organiserName, organiserName, !capped);
    }
}
