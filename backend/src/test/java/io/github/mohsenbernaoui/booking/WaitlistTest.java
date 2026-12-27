package io.github.mohsenbernaoui.booking;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import io.github.mohsenbernaoui.booking.booking.BookingService;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class WaitlistTest extends IntegrationTest {

    @Autowired
    BookingService service;

    private Response join(String token, int fromMinute, int toMinute) throws Exception {
        return send(post("/api/waitlist"), token, Map.of("resourceId", room, "title", "Retro",
                "startsAt", start.plus(Duration.ofMinutes(fromMinute)).toString(),
                "endsAt", start.plus(Duration.ofMinutes(toMinute)).toString()));
    }

    private long bookedId(String token, int fromMinute, int toMinute) throws Exception {
        var made = book(token, fromMinute, toMinute);
        assertThat(made.status()).isEqualTo(201);
        return made.body().at("/id").asLong();
    }

    private long confirmed(String organiser) {
        return count("select count(*) from booking where status = 'CONFIRMED' and organiser_id = '" + organiser + "'");
    }

    private long waiting() {
        return count("select count(*) from waitlist_entry");
    }

    @Test
    void onlyATakenSlotCanBeWaitedForAndOnlyOnce() throws Exception {
        assertThat(join(eli, 0, 60).status()).isEqualTo(409);
        bookedId(eva, 0, 60);

        assertThat(join(eva, 0, 60).status()).isEqualTo(409);
        assertThat(join(eli, 0, 60).status()).isEqualTo(201);
        assertThat(join(eli, 0, 60).status()).isEqualTo(409);
        assertThat(waiting()).isEqualTo(1);
    }

    @Test
    void cancellingBooksWhoeverHasWaitedLongest() throws Exception {
        long held = bookedId(eva, 0, 60);
        assertThat(join(eli, 0, 60).status()).isEqualTo(201);
        assertThat(join(max, 30, 90).status()).isEqualTo(201);

        assertThat(send(post("/api/bookings/" + held + "/cancel"), eva, null).status()).isEqualTo(200);

        assertThat(confirmed("eli")).isEqualTo(1);
        assertThat(confirmed("max")).isZero();
        assertThat(waiting()).isEqualTo(1);
        assertThat(count("select count(*) from audit_entry where action = 'BOOKING_FROM_WAITLIST'")).isEqualTo(1);
    }

    @Test
    void nobodyCanJumpTheQueueByBookingAtTheSameMoment() throws Exception {
        long held = bookedId(eva, 0, 60);
        assertThat(join(eli, 0, 60).status()).isEqualTo(201);

        var statuses = atOnce(30, n -> n == 15
                ? send(post("/api/bookings/" + held + "/cancel"), eva, null)
                : book(max, 0, 60));

        assertThat(statuses).containsOnly(200, 409);
        assertThat(confirmed("eli")).isEqualTo(1);
        assertThat(confirmed("max")).isZero();
    }

    @Test
    void aSlotOnlyPartlyFreedStaysInTheQueue() throws Exception {
        long first = bookedId(eva, 0, 30);
        bookedId(max, 30, 60);
        assertThat(join(eli, 0, 60).status()).isEqualTo(201);

        assertThat(send(post("/api/bookings/" + first + "/cancel"), eva, null).status()).isEqualTo(200);

        assertThat(confirmed("eli")).isZero();
        assertThat(waiting()).isEqualTo(1);
    }

    @Test
    void aReleasedRoomGoesToTheWaitingListForTheRestOfTheSlot() throws Exception {
        Instant began = Instant.now().minus(Duration.ofMinutes(16));
        Instant ends = began.plus(Duration.ofMinutes(60));
        jdbc.update("""
                insert into booking (resource_id, organiser_id, organiser_name, title, starts_at, ends_at, status,
                                     created_at)
                values (?, 'eva', 'eva', 'Held', ?, ?, 'CONFIRMED', now())""", room, java.sql.Timestamp.from(began),
                java.sql.Timestamp.from(ends));
        jdbc.update("""
                insert into waitlist_entry (resource_id, organiser_id, organiser_name, title, starts_at, ends_at,
                                            capped, created_at)
                values (?, 'eli', 'eli', 'Retro', ?, ?, true, now())""", room, java.sql.Timestamp.from(began),
                java.sql.Timestamp.from(ends));

        service.releaseNoShows();

        assertThat(confirmed("eli")).isEqualTo(1);
        assertThat(count("select count(*) from booking where organiser_id = 'eli' and starts_at > "
                + "now() - interval '2 minutes'")).isEqualTo(1);
        assertThat(waiting()).isZero();
    }

    @Test
    void leavingTheListBelongsToTheOwnerOrAManager() throws Exception {
        long held = bookedId(eva, 0, 60);
        long entry = join(eli, 0, 60).body().at("/id").asLong();

        assertThat(send(delete("/api/waitlist/" + entry), eva, null).status()).isEqualTo(403);
        assertThat(fetch("/api/waitlist/mine", eli).body().size()).isEqualTo(1);
        assertThat(fetch("/api/waitlist/mine", eva).body().size()).isZero();
        assertThat(send(delete("/api/waitlist/" + entry), eli, null).status()).isEqualTo(204);

        send(post("/api/bookings/" + held + "/cancel"), eva, null);
        assertThat(confirmed("eli")).isZero();
    }
}
