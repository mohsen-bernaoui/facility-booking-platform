package io.github.mohsenbernaoui.booking.booking;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.mohsenbernaoui.booking.resource.Resource;
import io.github.mohsenbernaoui.booking.resource.ResourceType;
import io.github.mohsenbernaoui.booking.security.CurrentUser;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;

class BookingTest {

    private static final Instant NOW = Instant.parse("2026-03-02T09:00:00Z");
    private static final CurrentUser OWNER = new CurrentUser("1", "owner", "Owner", false);
    private final Resource room = new Resource("Atlas", ResourceType.ROOM, "Floor 1", 8, "");

    private Booking book(Instant start, Duration length) {
        return Booking.make(room, OWNER, "Planning", start, start.plus(length), NOW);
    }

    @Test
    void acceptsABookingStartingNowAndLastingEightHours() {
        assertThat(book(NOW, Duration.ofHours(8)).getStatus()).isEqualTo(BookingStatus.CONFIRMED);
    }

    @Test
    void refusesBackwardPastAndOverlongTimes() {
        assertThatThrownBy(() -> book(NOW, Duration.ZERO)).hasMessageContaining("after the start");
        assertThatThrownBy(() -> book(NOW.minus(Duration.ofMinutes(2)), Duration.ofHours(1)))
                .hasMessageContaining("in the past");
        assertThatThrownBy(() -> book(NOW, Duration.ofHours(8).plusMinutes(1))).hasMessageContaining("8 hours");
    }

    @Test
    void refusesVeryShortAndVeryDistantBookings() {
        assertThatThrownBy(() -> book(NOW, Duration.ofMinutes(14))).hasMessageContaining("15 minutes");
        assertThatThrownBy(() -> book(NOW.plus(Duration.ofDays(366)), Duration.ofHours(1)))
                .hasMessageContaining("a year ahead");
        assertThat(book(NOW.plus(Duration.ofDays(365)), Duration.ofMinutes(15))).isNotNull();
    }

    @Test
    void refusesADeactivatedResource() {
        room.change("Atlas", ResourceType.ROOM, "Floor 1", 8, "", false);

        assertThatThrownBy(() -> book(NOW, Duration.ofHours(1))).hasMessageContaining("can no longer be booked");
    }

    @Test
    void onlyTheOrganiserOrAManagerCanCancel() {
        var stranger = new CurrentUser("2", "stranger", "Stranger", false);
        var manager = new CurrentUser("3", "manager", "Manager", true);
        var booking = book(NOW, Duration.ofHours(1));

        assertThatThrownBy(() -> booking.cancel(stranger, NOW)).isInstanceOf(AccessDeniedException.class);
        booking.cancel(manager, NOW);

        assertThat(booking.getStatus()).isEqualTo(BookingStatus.CANCELLED);
        assertThatThrownBy(() -> booking.cancel(OWNER, NOW)).hasMessageContaining("already cancelled");
    }

    @Test
    void cannotCancelOnceItHasEnded() {
        var booking = book(NOW, Duration.ofHours(1));

        assertThatThrownBy(() -> booking.cancel(OWNER, NOW.plus(Duration.ofHours(1))))
                .hasMessageContaining("has ended");
    }
}
