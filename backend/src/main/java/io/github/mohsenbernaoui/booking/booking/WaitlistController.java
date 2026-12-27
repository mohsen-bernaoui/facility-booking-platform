package io.github.mohsenbernaoui.booking.booking;

import io.github.mohsenbernaoui.booking.security.CurrentUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
class WaitlistController {

    record NewWait(@NotNull Long resourceId, @NotBlank @Size(max = 120) String title, @NotNull Instant startsAt,
            @NotNull Instant endsAt) {
    }

    private final WaitlistService waitlist;

    WaitlistController(WaitlistService waitlist) {
        this.waitlist = waitlist;
    }

    @PostMapping("/api/waitlist")
    @ResponseStatus(HttpStatus.CREATED)
    WaitlistService.Entry join(@Valid @RequestBody NewWait body, JwtAuthenticationToken token) {
        return waitlist.join(body.resourceId(), body.title().strip(), body.startsAt(), body.endsAt(),
                CurrentUser.of(token));
    }

    @GetMapping("/api/waitlist/mine")
    List<WaitlistService.Entry> mine(JwtAuthenticationToken token) {
        return waitlist.mine(CurrentUser.of(token));
    }

    @DeleteMapping("/api/waitlist/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void leave(@PathVariable Long id, JwtAuthenticationToken token) {
        waitlist.leave(id, CurrentUser.of(token));
    }
}
