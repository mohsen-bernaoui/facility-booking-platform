package io.github.mohsenbernaoui.booking;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The real application against a real PostgreSQL. Tokens are signed here and verified by the
 * configured decoder, which fetches the public key from a small local server.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(ApiTest.Database.class)
class ApiTest {

    @TestConfiguration(proxyBeanMethods = false)
    static class Database {
        @Bean
        @ServiceConnection
        PostgreSQLContainer postgres() {
            return new PostgreSQLContainer(DockerImageName.parse("postgres:17-alpine"));
        }
    }

    record Response(int status, JsonNode body) {
    }

    private static final String ISSUER = "http://issuer.test/realms/booking";
    private static final RSAKey KEY = newKey();
    private static final String KEYS_URL = serve(new JWKSet(KEY.toPublicJWK()).toString());

    @DynamicPropertySource
    static void identityProvider(DynamicPropertyRegistry registry) {
        registry.add("spring.security.oauth2.resourceserver.jwt.issuer-uri", () -> ISSUER);
        registry.add("spring.security.oauth2.resourceserver.jwt.jwk-set-uri", () -> KEYS_URL);
    }

    @Autowired
    MockMvc mvc;
    @Autowired
    JsonMapper json;
    @Autowired
    JdbcTemplate jdbc;

    private final String eva = token("eva", "Eva", "EMPLOYEE");
    private final String eli = token("eli", "Eli", "EMPLOYEE");
    private final String max = token("max", "Max", "MANAGER");
    private final String ada = token("ada", "Ada", "ADMIN");
    private final Instant start = Instant.now().plus(Duration.ofDays(1)).truncatedTo(ChronoUnit.HOURS);
    private long room;

    @BeforeEach
    void freshData() throws Exception {
        jdbc.execute("truncate booking, resource, audit_entry restart identity");
        room = send(post("/api/admin/resources"), ada, details("Atlas", true, 0))
                .body().at("/resource/id").asLong();
        jdbc.execute("truncate audit_entry restart identity");
    }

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

    private interface Request {
        Response send(int number) throws Exception;
    }

    /** Sends that many requests at the same moment and returns their statuses. */
    private List<Integer> atOnce(int number, Request request) throws Exception {
        var requests = new ArrayList<Callable<Integer>>();
        for (int i = 0; i < number; i++) {
            int n = i;
            requests.add(() -> request.send(n).status());
        }
        var statuses = new ArrayList<Integer>();
        var pool = Executors.newFixedThreadPool(number);
        try {
            for (var result : pool.invokeAll(requests)) {
                statuses.add(result.get());
            }
        } finally {
            pool.shutdown();
        }
        return statuses;
    }

    private static Map<String, Object> details(String name, boolean active, long version) {
        return Map.of("name", name, "type", "ROOM", "location", "Floor 1", "capacity", 8, "description", "",
                "active", active, "version", version);
    }

    private Response book(String token, int fromMinute, int toMinute) throws Exception {
        return send(post("/api/bookings"), token, Map.of("resourceId", room, "title", "Planning",
                "startsAt", start.plus(Duration.ofMinutes(fromMinute)).toString(),
                "endsAt", start.plus(Duration.ofMinutes(toMinute)).toString()));
    }

    private Response schedule(String token) throws Exception {
        return fetch("/api/schedule?from=" + start.minus(Duration.ofHours(12)) + "&to="
                + start.plus(Duration.ofHours(12)), token);
    }

    private Response fetch(String url, String token) throws Exception {
        return send(get(url), token, null);
    }

    private Response send(MockHttpServletRequestBuilder request, String token, Object body) throws Exception {
        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
        }
        var response = mvc.perform(request).andReturn().getResponse();
        String text = response.getContentAsString();
        return new Response(response.getStatus(), text.isBlank() ? null : json.readTree(text));
    }

    private int count(String sql) {
        return jdbc.queryForObject(sql, Integer.class);
    }

    private static String token(String subject, String name, String role) {
        return sign(subject, name, role, ISSUER, "booking-api", Instant.now().plusSeconds(300), KEY);
    }

    private static String sign(String subject, String name, String role, String issuer, String audience,
            Instant expires, RSAKey key) {
        var claims = new JWTClaimsSet.Builder().subject(subject).issuer(issuer).audience(audience)
                .claim("preferred_username", subject).claim("name", name).claim("realm_access", Map.of("roles", List.of(role)))
                .issueTime(Date.from(expires.minusSeconds(900))).expirationTime(Date.from(expires)).build();
        var jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(KEY.getKeyID()).build(), claims);
        try {
            jwt.sign(new RSASSASigner(key));
        } catch (JOSEException e) {
            throw new IllegalStateException(e);
        }
        return jwt.serialize();
    }

    private static RSAKey newKey() {
        try {
            return new RSAKeyGenerator(2048).keyID("test").generate();
        } catch (JOSEException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String serve(String body) {
        try {
            var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            server.createContext("/keys", exchange -> {
                exchange.getResponseHeaders().add("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, bytes.length);
                exchange.getResponseBody().write(bytes);
                exchange.close();
            });
            server.start();
            return "http://127.0.0.1:" + server.getAddress().getPort() + "/keys";
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
