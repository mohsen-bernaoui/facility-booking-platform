package io.github.mohsenbernaoui.booking;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import org.springframework.context.annotation.Bean;
import org.testcontainers.utility.DockerImageName;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.test.context.TestConfiguration;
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
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The real application against a real PostgreSQL. Tokens are signed here and verified by the
 * configured decoder, which fetches the public key from a small local server.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(IntegrationTest.Database.class)
abstract class IntegrationTest {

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

    record Raw(int status, String text) {
    }

    Raw raw(String path, String token) throws Exception {
        var response = mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(path)
                .header("Authorization", "Bearer " + token)).andReturn().getResponse();
        response.setCharacterEncoding("UTF-8");
        return new Raw(response.getStatus(), response.getContentAsString());
    }

    Response book(String token, long resource, Instant from, int minutes, int weeks) throws Exception {
        return send(post("/api/bookings"), token, Map.of("resourceId", resource, "title", "Weekly",
                "startsAt", from.toString(), "endsAt", from.plus(Duration.ofMinutes(minutes)).toString(),
                "repeatWeeks", weeks, "timeZone", "Europe/Paris"));
    }

    static final String ISSUER = "http://issuer.test/realms/booking";
    static final RSAKey KEY = newKey();
    static final String KEYS_URL = serve(new JWKSet(KEY.toPublicJWK()).toString());

    @DynamicPropertySource
    static void identityProvider(DynamicPropertyRegistry registry) {
        // The scheduled release would otherwise run in the middle of a test.
        registry.add("booking.release-interval", () -> "10h");
        registry.add("spring.security.oauth2.resourceserver.jwt.issuer-uri", () -> ISSUER);
        registry.add("spring.security.oauth2.resourceserver.jwt.jwk-set-uri", () -> KEYS_URL);
    }

    @Autowired
    MockMvc mvc;
    @Autowired
    JsonMapper json;
    @Autowired
    JdbcTemplate jdbc;

    final String eva = token("eva", "Eva", "EMPLOYEE");
    final String eli = token("eli", "Eli", "EMPLOYEE");
    final String max = token("max", "Max", "MANAGER");
    final String ada = token("ada", "Ada", "ADMIN");
    final Instant start = Instant.now().plus(Duration.ofDays(1)).truncatedTo(ChronoUnit.HOURS);
    long room;

    @BeforeEach
    void freshData() throws Exception {
        jdbc.execute("truncate booking, waitlist_entry, resource, audit_entry restart identity");
        room = send(post("/api/admin/resources"), ada, details("Atlas", true, 0))
                .body().at("/resource/id").asLong();
        jdbc.execute("truncate audit_entry restart identity");
    }

    interface Request {
        Response send(int number) throws Exception;
    }

    /** Sends that many requests at the same moment and returns their statuses. */
    List<Integer> atOnce(int number, Request request) throws Exception {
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

    static Map<String, Object> details(String name, boolean active, long version) {
        return Map.of("name", name, "type", "ROOM", "location", "Floor 1", "capacity", 8, "description", "",
                "active", active, "version", version);
    }

    Response book(String token, int fromMinute, int toMinute) throws Exception {
        return send(post("/api/bookings"), token, Map.of("resourceId", room, "title", "Planning",
                "startsAt", start.plus(Duration.ofMinutes(fromMinute)).toString(),
                "endsAt", start.plus(Duration.ofMinutes(toMinute)).toString()));
    }

    Response schedule(String token) throws Exception {
        return fetch("/api/schedule?from=" + start.minus(Duration.ofHours(12)) + "&to="
                + start.plus(Duration.ofHours(12)), token);
    }

    Response fetch(String url, String token) throws Exception {
        return send(get(url), token, null);
    }

    Response send(MockHttpServletRequestBuilder request, String token, Object body) throws Exception {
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

    int count(String sql) {
        return jdbc.queryForObject(sql, Integer.class);
    }

    static String token(String subject, String name, String role) {
        return sign(subject, name, role, ISSUER, "booking-api", Instant.now().plusSeconds(300), KEY);
    }

    static String sign(String subject, String name, String role, String issuer, String audience,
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

    static RSAKey newKey() {
        try {
            return new RSAKeyGenerator(2048).keyID("test").generate();
        } catch (JOSEException e) {
            throw new IllegalStateException(e);
        }
    }

    static String serve(String body) {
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
