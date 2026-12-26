package io.github.mohsenbernaoui.booking;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import io.github.mohsenbernaoui.booking.booking.BookingService;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class CheckInAndSeriesTest extends IntegrationTest {

    @Autowired
    BookingService service;

    private long insert(String organiser, Instant starts, int minutes, Instant checkedIn) {
        return jdbc.queryForObject("""
                insert into booking (resource_id, organiser_id, organiser_name, title, starts_at, ends_at, status,
                                     created_at, checked_in_at)
                values (?, ?, ?, 'Held', ?, ?, 'CONFIRMED', now(), ?) returning id""", Long.class, room, organiser,
                organiser, java.sql.Timestamp.from(starts), java.sql.Timestamp.from(starts.plus(Duration.ofMinutes(minutes))),
                checkedIn == null ? null : java.sql.Timestamp.from(checkedIn));
    }

    private String status(long id) {
        return jdbc.queryForObject("select status from booking where id = ?", String.class, id);
    }

    @Test
    void releasesOnlyBookingsWhoseCheckInTimeHasPassed() throws Exception {
        Instant now = Instant.now();
        long missed = insert("eva", now.minus(Duration.ofMinutes(16)), 60, null);
        long attended = insert("eli", now.minus(Duration.ofHours(3)), 60, now.minus(Duration.ofHours(3)));

        service.releaseNoShows();
        service.releaseNoShows();

        assertThat(status(missed)).isEqualTo("RELEASED");
        assertThat(status(attended)).isEqualTo("CONFIRMED");
        assertThat(count("select count(*) from audit_entry where action = 'BOOKING_RELEASED'")).isEqualTo(1);
        assertThat(send(post("/api/bookings/" + missed + "/check-in"), eva, null).status()).isEqualTo(409);
        // The slot is free for someone else straight away.
        assertThat(book(eli, room, Instant.now(), 20, 1).status()).isEqualTo(201);
    }

    @Test
    void checkInBelongsToTheOrganiserAndHasAWindow() throws Exception {
        Instant now = Instant.now();
        long current = insert("eva", now.minus(Duration.ofMinutes(5)), 30, null);
        long tomorrow = insert("eva", now.plus(Duration.ofDays(1)), 30, null);

        assertThat(send(post("/api/bookings/" + current + "/check-in"), eli, null).status()).isEqualTo(403);
        assertThat(send(post("/api/bookings/" + tomorrow + "/check-in"), eva, null).status()).isEqualTo(409);
        var done = send(post("/api/bookings/" + current + "/check-in"), eva, null);
        assertThat(done.status()).isEqualTo(200);
        assertThat(done.body().at("/checkedIn").asBoolean()).isTrue();
        assertThat(send(post("/api/bookings/" + current + "/check-in"), eva, null).status()).isEqualTo(200);
        assertThat(count("select count(*) from audit_entry where action = 'BOOKING_CHECKED_IN'")).isEqualTo(1);

        service.releaseNoShows();
        assertThat(status(current)).isEqualTo("CONFIRMED");
    }

    @Test
    void aSeriesIsAllOrNothingAndNamesTheClashes() throws Exception {
        Instant third = start.plus(Duration.ofDays(14));
        assertThat(book(eli, room, third, 60, 1).status()).isEqualTo(201);

        var refused = book(eva, room, start, 60, 4);

        assertThat(refused.status()).isEqualTo(409);
        assertThat(refused.body().at("/clashes").size()).isEqualTo(1);
        assertThat(Instant.parse(refused.body().at("/clashes/0").asString())).isEqualTo(third);
        assertThat(count("select count(*) from booking where organiser_id = 'eva'")).isZero();

        assertThat(book(eva, room, start, 60, 2).status()).isEqualTo(201);
        assertThat(count("select count(distinct series_id) from booking where organiser_id = 'eva'")).isEqualTo(1);
    }

    @Test
    void repeatsAtTheSameLocalTimeAcrossAClockChange() throws Exception {
        ZoneId paris = ZoneId.of("Europe/Paris");
        // The next spring-forward Sunday that is in the future but within a year.
        var change = paris.getRules().nextTransition(Instant.now());
        while (!change.isGap()) {
            change = paris.getRules().nextTransition(change.getInstant().plusSeconds(1));
        }
        var before = change.getDateTimeBefore().toLocalDate().minusDays(3).atTime(10, 0).atZone(paris);

        assertThat(book(eva, room, before.toInstant(), 60, 2).status()).isEqualTo(201);

        var starts = jdbc.queryForList("select starts_at from booking order by starts_at", java.sql.Timestamp.class);
        assertThat(starts).extracting(t -> t.toInstant().atZone(paris).getHour()).containsExactly(10, 10);
        assertThat(Duration.between(starts.get(0).toInstant(), starts.get(1).toInstant()))
                .isEqualTo(Duration.ofDays(7).minusHours(1));
    }

    @Test
    void cancellingASeriesKeepsEarlierWeeksAndNeedsTheOrganiser() throws Exception {
        assertThat(book(eva, room, start, 60, 4).status()).isEqualTo(201);
        long second = jdbc.queryForObject("select id from booking order by starts_at offset 1 limit 1", Long.class);

        assertThat(send(post("/api/bookings/" + second + "/cancel-series"), eli, null).status()).isEqualTo(403);
        assertThat(send(post("/api/bookings/" + second + "/cancel-series"), eva, null).status()).isEqualTo(200);

        assertThat(count("select count(*) from booking where status = 'CONFIRMED'")).isEqualTo(1);
        assertThat(count("select count(*) from audit_entry where action = 'BOOKING_CANCELLED'")).isEqualTo(3);
    }

    @Test
    void calendarFilesEscapeTitlesAndStayPrivate() throws Exception {
        var made = send(post("/api/bookings"), eva, Map.of("resourceId", room, "title", "A; B, C\r\nATTENDEE:x",
                "startsAt", start.toString(), "endsAt", start.plus(1, ChronoUnit.HOURS).toString()));
        long id = made.body().at("/id").asLong();

        assertThat(raw("/api/bookings/" + id + "/calendar.ics", eli).status()).isEqualTo(403);
        var file = raw("/api/bookings/" + id + "/calendar.ics", eva);
        assertThat(file.status()).isEqualTo(200);
        assertThat(file.text()).contains("SUMMARY:A\\; B\\, C\\nATTENDEE:x\r\n").doesNotContain("\r\nATTENDEE");
    }

    @Test
    void usageIsForAdministratorsAndCountsNoShows() throws Exception {
        Instant yesterday = Instant.now().minus(Duration.ofDays(1));
        insert("eva", yesterday, 90, yesterday);
        insert("eli", yesterday.plus(Duration.ofHours(3)), 60, null);
        service.releaseNoShows();

        assertThat(fetch("/api/admin/usage", max).status()).isEqualTo(403);
        var row = fetch("/api/admin/usage", ada).body().get(0);
        assertThat(row.at("/bookings").asLong()).isEqualTo(1);
        assertThat(row.at("/hours").asDouble()).isEqualTo(1.5);
        assertThat(row.at("/noShows").asLong()).isEqualTo(1);
    }
}
