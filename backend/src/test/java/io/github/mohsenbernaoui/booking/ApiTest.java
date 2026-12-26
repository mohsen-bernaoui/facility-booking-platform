package io.github.mohsenbernaoui.booking;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ApiTest extends IntegrationTest {

    @Test
    void acceptsOnlyTokensFromOurIssuerForOurApiThatHaveNotExpired() throws Exception {
        Instant soon = Instant.now().plusSeconds(300);
        assertThat(schedule(sign("eva", "Eva", "EMPLOYEE", ISSUER, "booking-api", soon, KEY)).status()).isEqualTo(200);

        assertThat(schedule(null).status()).isEqualTo(401);
        assertThat(schedule(sign("eva", "Eva", "EMPLOYEE", "http://evil.test", "booking-api", soon, KEY)).status())
                .isEqualTo(401);
        assertThat(schedule(sign("eva", "Eva", "EMPLOYEE", ISSUER, "another-api", soon, KEY)).status()).isEqualTo(401);
        assertThat(schedule(sign("eva", "Eva", "EMPLOYEE", ISSUER, "booking-api",
                Instant.now().minusSeconds(600), KEY)).status()).isEqualTo(401);
        assertThat(schedule(sign("eva", "Eva", "EMPLOYEE", ISSUER, "booking-api", soon, newKey())).status())
                .isEqualTo(401);
    }

    @Test
    void givesEachRoleExactlyItsOwnDoors() throws Exception {
        String nobody = token("x", "No Role", "offline_access");
        assertThat(schedule(nobody).status()).isEqualTo(403);

        for (String token : List.of(eva, max)) {
            assertThat(fetch("/api/admin/resources", token).status()).isEqualTo(403);
            assertThat(fetch("/api/admin/audit", token).status()).isEqualTo(403);
            assertThat(send(post("/api/admin/resources"), token, details("New", true, 0)).status()).isEqualTo(403);
        }
        assertThat(fetch("/api/manage/bookings", eva).status()).isEqualTo(403);
        assertThat(fetch("/api/manage/bookings", max).status()).isEqualTo(200);
        assertThat(fetch("/api/manage/bookings", ada).status()).isEqualTo(200);
        assertThat(fetch("/api/admin/audit", ada).status()).isEqualTo(200);
    }

    @Test
    void refusesEveryKindOfOverlapButAllowsBackToBack() throws Exception {
        assertThat(book(eva, 0, 60).status()).isEqualTo(201);

        for (int[] slot : new int[][] {{0, 60}, {30, 90}, {-30, 30}, {15, 45}, {-15, 75}}) {
            var refused = book(eli, slot[0], slot[1]);
            assertThat(refused.status()).as("%s to %s", slot[0], slot[1]).isEqualTo(409);
            assertThat(refused.body().get("detail").asString()).contains("just been booked");
        }
        assertThat(book(eli, 60, 120).status()).isEqualTo(201);
        assertThat(book(eli, -60, 0).status()).isEqualTo(201);
    }

    @Test
    void letsExactlyOneOfABurstWinWithoutFailingTheRest() throws Exception {
        for (int round = 0; round < 6; round++) {
            int minute = round * 60;
            assertThat(atOnce(60, i -> book(eva, minute, minute + 60)))
                    .as("round %s", round)
                    .containsOnly(201, 409)
                    .filteredOn(status -> status == 201).hasSize(1);
        }
        assertThat(count("select count(*) from booking")).isEqualTo(6);
        assertThat(count("select count(*) from audit_entry")).isEqualTo(6);
    }

    @Test
    void capsUpcomingBookingsPerEmployeeEvenWhenRacing() throws Exception {
        jdbc.update("""
                insert into booking (resource_id, organiser_id, organiser_name, title, starts_at, ends_at, status,
                                     created_at)
                select ?, 'eva', 'Eva', 'x', now() + interval '10 days' + n * interval '1 hour',
                       now() + interval '10 days' + (n + 1) * interval '1 hour', 'CONFIRMED', now()
                from generate_series(1, 49) n""", room);

        assertThat(atOnce(10, i -> book(eva, i * 60, i * 60 + 30)))
                .filteredOn(status -> status == 201).hasSize(1);
        assertThat(book(eva, 900, 930).body().get("detail").asString()).contains("50 upcoming bookings");
        assertThat(book(eli, 900, 930).status()).as("someone else").isEqualTo(201);
        assertThat(book(max, 960, 990).status()).as("a manager is not capped").isEqualTo(201);
    }

    @Test
    void namesTheAccountInTheAuditLogNotJustTheDisplayName() throws Exception {
        String impostor = token("eva", "Ada", "EMPLOYEE");
        book(impostor, 0, 60);

        var entry = fetch("/api/admin/audit", ada).body().at("/items/0");
        assertThat(entry.get("actor").asString()).isEqualTo("Ada");
        assertThat(entry.get("username").asString()).isEqualTo("eva");
        assertThat(fetch("/api/admin/audit?actor=ev", ada).body().get("total").asInt()).isEqualTo(1);
    }

    @Test
    void copesWithTheLongestNames() throws Exception {
        String longName = token("eva", "N".repeat(161), "EMPLOYEE");
        var booked = book(longName, 0, 60);
        assertThat(booked.status()).isEqualTo(201);
        send(put("/api/admin/resources/" + room), ada, details("R".repeat(80), true, 0));

        assertThat(send(post("/api/bookings/" + booked.body().get("id").asLong() + "/cancel"), longName, null)
                .status()).isEqualTo(200);
    }

    @Test
    void answersUnstorableInputWithABadRequest() throws Exception {
        var nul = Map.of("resourceId", room, "title", "a\u0000b", "startsAt", start.toString(),
                "endsAt", start.plusSeconds(3600).toString());
        assertThat(send(post("/api/bookings"), eva, nul).status()).isEqualTo(400);
        assertThat(fetch("/api/schedule?from=-5000-01-01T00:00:00Z&to=-5000-01-02T00:00:00Z", eva).status())
                .isEqualTo(400);
        assertThat(send(post("/api/bookings"), eva, Map.of("resourceId", room, "title", "x",
                "startsAt", "+300000-01-01T00:00:00Z", "endsAt", "+300000-01-01T01:00:00Z")).status()).isEqualTo(400);
    }

    @Test
    void refusesATokenThatNamesNoUser() throws Exception {
        String anonymous = token(null, "Ghost", "EMPLOYEE");

        assertThat(fetch("/api/bookings/mine", anonymous).status()).isEqualTo(403);
    }

    @Test
    void writesNoAuditEntryWhenNothingChanged() throws Exception {
        send(put("/api/admin/resources/" + room), ada, details("Atlas", true, 0));

        assertThat(count("select count(*) from audit_entry")).isZero();
    }

    @Test
    void protectsOtherPeoplesBookings() throws Exception {
        long id = book(eva, 0, 60).body().get("id").asLong();

        var seenByEli = schedule(eli).body().at("/0/bookings/0");
        assertThat(seenByEli.get("organiser").asString()).isEqualTo("Eva");
        assertThat(seenByEli.get("title").isNull()).isTrue();
        assertThat(seenByEli.get("canCancel").asBoolean()).isFalse();
        assertThat(schedule(max).body().at("/0/bookings/0/title").asString()).isEqualTo("Planning");

        assertThat(send(post("/api/bookings/" + id + "/cancel"), eli, null).status()).isEqualTo(403);
        assertThat(send(post("/api/bookings/" + id + "/cancel"), max, null).status()).isEqualTo(200);
        assertThat(book(eli, 0, 60).status()).as("a cancelled slot is free again").isEqualTo(201);
        assertThat(fetch("/api/bookings/mine", eva).body().get("total").asInt()).isZero();
        assertThat(fetch("/api/bookings/mine?past=true", eva).body().at("/items/0/status").asString())
                .isEqualTo("CANCELLED");
    }

    @Test
    void recordsEveryChangeAndNothingThatFailed() throws Exception {
        long id = book(eva, 0, 60).body().get("id").asLong();
        book(eli, 0, 60);
        send(post("/api/bookings/" + id + "/cancel"), eli, null);
        send(post("/api/bookings/" + id + "/cancel"), eva, null);
        send(put("/api/admin/resources/" + room), ada, details("Atlas", false, 0));

        var audit = fetch("/api/admin/audit", ada).body();
        assertThat(audit.get("total").asInt()).isEqualTo(3);
        assertThat(audit.get("items").valueStream().map(e -> e.get("action").asString()).toList())
                .containsExactly("RESOURCE_DEACTIVATED", "BOOKING_CANCELLED", "BOOKING_CREATED");
        var day = DateTimeFormatter.ofPattern("d MMM uuuu HH:mm", Locale.US).withZone(ZoneOffset.UTC);
        assertThat(audit.at("/items/2/target").asString())
                .startsWith("Booking #" + id + ": Atlas, " + day.format(start) + " to ")
                .endsWith(" UTC, for Eva");
        assertThat(fetch("/api/admin/audit?actor=ev&action=BOOKING_CREATED", ada).body().get("total").asInt())
                .isEqualTo(1);
        assertThat(fetch("/api/admin/audit?actor=%25", ada).body().get("total").asInt()).isZero();
    }

    @Test
    void managesResourcesWithoutLosingHistory() throws Exception {
        book(eva, 0, 60);

        var taken = send(post("/api/admin/resources"), ada, details("Atlas", true, 0));
        assertThat(taken.status()).isEqualTo(409);
        assertThat(taken.body().at("/errors/name").asString()).contains("already has that name");
        assertThat(send(post("/api/admin/resources"), ada, Map.of("name", " ")).status()).isEqualTo(400);

        var deactivated = send(put("/api/admin/resources/" + room), ada, details("Atlas", false, 0));
        assertThat(deactivated.body().get("upcomingBookings").asInt()).isEqualTo(1);
        assertThat(send(put("/api/admin/resources/" + room), ada, details("Atlas", true, 0)).status())
                .as("an edit made from an old copy").isEqualTo(409);
        assertThat(schedule(eva).body().size()).isZero();
        assertThat(book(eli, 120, 180).status()).isEqualTo(400);
        assertThat(fetch("/api/bookings/mine", eva).body().get("total").asInt()).isEqualTo(1);
    }

    @Test
    void asksForAVersionOnlyWhenChangingAResource() throws Exception {
        var withoutVersion = new HashMap<>(details("Birch", true, 0));
        withoutVersion.remove("version");

        assertThat(send(post("/api/admin/resources"), ada, withoutVersion).status()).isEqualTo(201);
        assertThat(send(put("/api/admin/resources/" + room), ada, withoutVersion).status())
                .as("an edit that does not say what it was based on").isEqualTo(409);
    }

    @Test
    void validatesBookingsAndSearches() throws Exception {
        assertThat(book(eva, 60, 0).status()).isEqualTo(400);
        assertThat(send(post("/api/bookings"), eva, Map.of("title", " ")).status()).isEqualTo(400);
        assertThat(send(post("/api/bookings"), eva, Map.of("resourceId", 999, "title", "x",
                "startsAt", start.toString(), "endsAt", start.plusSeconds(3600).toString())).status()).isEqualTo(404);
        assertThat(fetch("/api/schedule?from=" + start + "&to=" + start.plus(Duration.ofDays(30)), eva).status())
                .isEqualTo(400);
        assertThat(fetch("/api/schedule?from=" + start + "&to=" + start.plusSeconds(60) + "&minCapacity=100", eva)
                .body().size()).isZero();
        assertThat(fetch("/api/bookings/mine?page=2147483647", eva).status()).isEqualTo(200);
    }
}
