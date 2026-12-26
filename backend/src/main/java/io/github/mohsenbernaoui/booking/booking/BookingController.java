package io.github.mohsenbernaoui.booking.booking;

import io.github.mohsenbernaoui.booking.resource.ResourceType;
import io.github.mohsenbernaoui.booking.security.CurrentUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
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
            @NotNull Instant endsAt) {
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
        return bookings.book(body.resourceId(), body.title().strip(), body.startsAt(), body.endsAt(),
                CurrentUser.of(token));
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
