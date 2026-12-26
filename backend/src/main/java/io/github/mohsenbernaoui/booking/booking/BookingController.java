package io.github.mohsenbernaoui.booking.booking;

import io.github.mohsenbernaoui.booking.resource.ResourceType;
import io.github.mohsenbernaoui.booking.security.CurrentUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.nio.charset.StandardCharsets;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.server.ResponseStatusException;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
class BookingController {

    record NewBooking(@NotNull Long resourceId, @NotBlank @Size(max = 120) String title, @NotNull Instant startsAt,
            @NotNull Instant endsAt,
            /** How many weeks in a row, the first included. Once when left out. */
            @Min(1) @Max(12) Integer repeatWeeks,
            /** The organiser's IANA time zone, needed to repeat at the same local time. */
            @Size(max = 60) String timeZone) {
    }

    private final BookingService bookings;

    BookingController(BookingService bookings) {
        this.bookings = bookings;
    }

    @GetMapping("/api/schedule")
    List<BookingViews.Row> schedule(@RequestParam Instant from, @RequestParam Instant to,
            @RequestParam(required = false) ResourceType type,
            @RequestParam(defaultValue = "1") int minCapacity,
            @RequestParam(defaultValue = "") String q,
            JwtAuthenticationToken token) {
        return bookings.schedule(from, to, type, minCapacity, q, CurrentUser.of(token));
    }

    @PostMapping("/api/bookings")
    @ResponseStatus(HttpStatus.CREATED)
    BookingViews.Booking book(@Valid @RequestBody NewBooking body, JwtAuthenticationToken token) {
        int weeks = body.repeatWeeks() == null ? 1 : body.repeatWeeks();
        return bookings.book(body.resourceId(), body.title().strip(), body.startsAt(), body.endsAt(), weeks,
                zone(body.timeZone(), weeks), CurrentUser.of(token));
    }

    private static ZoneId zone(String name, int weeks) {
        if (weeks == 1) {
            return ZoneOffset.UTC;
        }
        try {
            return ZoneId.of(name == null ? "" : name);
        } catch (DateTimeException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Say which time zone the series is in.");
        }
    }

    @PostMapping("/api/bookings/{id}/check-in")
    BookingViews.Booking checkIn(@PathVariable Long id, JwtAuthenticationToken token) {
        return bookings.checkIn(id, CurrentUser.of(token));
    }

    @PostMapping("/api/bookings/{id}/cancel-series")
    BookingViews.Booking cancelSeries(@PathVariable Long id, JwtAuthenticationToken token) {
        return bookings.cancelSeries(id, CurrentUser.of(token));
    }

    @GetMapping("/api/bookings/{id}/calendar.ics")
    ResponseEntity<byte[]> calendar(@PathVariable Long id, JwtAuthenticationToken token) {
        String file = bookings.calendar(id, CurrentUser.of(token));
        return ResponseEntity.ok()
                .contentType(new MediaType("text", "calendar", StandardCharsets.UTF_8))
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename("booking-" + id + ".ics").build().toString())
                .body(file.getBytes(StandardCharsets.UTF_8));
    }

    @PostMapping("/api/bookings/{id}/cancel")
    BookingViews.Booking cancel(@PathVariable Long id, JwtAuthenticationToken token) {
        return bookings.cancel(id, CurrentUser.of(token));
    }

    @GetMapping("/api/bookings/mine")
    BookingViews.Page mine(@RequestParam(defaultValue = "false") boolean past,
            @RequestParam(defaultValue = "0") int page, JwtAuthenticationToken token) {
        var user = CurrentUser.of(token);
        return bookings.list(user.id(), past, page, user);
    }

    /** Managers and admins only; the path rule is in {@code SecurityConfig}. */
    @GetMapping("/api/manage/bookings")
    BookingViews.Page everyone(@RequestParam(defaultValue = "false") boolean past,
            @RequestParam(defaultValue = "0") int page, JwtAuthenticationToken token) {
        return bookings.list(null, past, page, CurrentUser.of(token));
    }
}
