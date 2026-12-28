package io.github.mohsenbernaoui.booking;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.mohsenbernaoui.booking.noshow.NoShowRisk;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class NoShowReminderTest extends IntegrationTest {

    @Autowired
    NoShowRisk noShows;

    /** The model is held in memory, so it must not carry over into the next test class. */
    @AfterEach
    void forget() {
        jdbc.execute("truncate booking, waitlist_entry restart identity");
        noShows.learn();
    }

    @Test
    void asksOnlyTheForgetfulOrganiserAndOnlyShortlyBeforeTheStart() throws Exception {
        // Eva almost never turns up and Max always does.
        for (int i = 1; i <= 80; i++) {
            finished("eva", i, i % 5 != 0);
            finished("max", i + 80, false);
        }
        noShows.learn();

        Instant soon = Instant.now().plus(Duration.ofHours(3));
        assertThat(book(eva, room, soon, 60, 1).status()).isEqualTo(201);
        assertThat(book(max, room, soon.plus(Duration.ofHours(2)), 60, 1).status()).isEqualTo(201);
        assertThat(book(eva, room, soon.plus(Duration.ofDays(3)), 60, 1).status()).isEqualTo(201);

        var evas = fetch("/api/bookings/mine", eva).body().get("items");
        assertThat(evas.get(0).get("remind").asBoolean()).isTrue();
        assertThat(evas.get(1).get("remind").asBoolean()).as("three days away").isFalse();
        assertThat(fetch("/api/bookings/mine", max).body().at("/items/0/remind").asBoolean()).isFalse();
        for (var item : fetch("/api/manage/bookings", max).body().get("items")) {
            assertThat(item.get("remind").asBoolean()).as("a manager looking at everyone").isFalse();
        }
    }

    private void finished(String who, int daysAgo, boolean missed) {
        Instant start = Instant.now().minus(Duration.ofDays(daysAgo));
        jdbc.update("""
                insert into booking (resource_id, organiser_id, organiser_name, title, starts_at, ends_at, status,
                                     created_at, checked_in_at)
                values (?, ?, ?, 'Past', ?, ?, ?, ?, ?)""",
                room, who, who, Timestamp.from(start), Timestamp.from(start.plus(Duration.ofMinutes(30))),
                missed ? "RELEASED" : "CONFIRMED", Timestamp.from(start.minus(Duration.ofDays(1))),
                missed ? null : Timestamp.from(start));
    }
}
