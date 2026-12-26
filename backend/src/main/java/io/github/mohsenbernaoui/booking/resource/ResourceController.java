package io.github.mohsenbernaoui.booking.resource;

import io.github.mohsenbernaoui.booking.audit.AuditAction;
import io.github.mohsenbernaoui.booking.audit.AuditLog;
import io.github.mohsenbernaoui.booking.booking.BookingRepository;
import io.github.mohsenbernaoui.booking.security.CurrentUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Clock;
import java.util.List;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** Resources are deactivated, never deleted, so past bookings keep their meaning. */
@RestController
class ResourceController {

    record Details(
            @NotBlank @Size(max = 80) String name,
            @NotNull ResourceType type,
            @NotBlank @Size(max = 80) String location,
            @Min(1) @Max(1000) int capacity,
            @NotNull @Size(max = 500) String description,
            boolean active,
            /** The version the editor loaded. Required when changing a resource, ignored when creating. */
            Long version) {
    }

    record AdminView(ResourceView resource, long upcomingBookings) {
    }

    private final ResourceRepository resources;
    private final BookingRepository bookings;
    private final AuditLog audit;
    private final Clock clock;

    ResourceController(ResourceRepository resources, BookingRepository bookings, AuditLog audit, Clock clock) {
        this.resources = resources;
        this.bookings = bookings;
        this.audit = audit;
        this.clock = clock;
    }

    @GetMapping("/api/admin/resources")
    @Transactional(readOnly = true)
    List<AdminView> all() {
        return resources.findAllByOrderByName().stream().map(this::view).toList();
    }

    @GetMapping("/api/admin/resources/{id}")
    @Transactional(readOnly = true)
    AdminView one(@PathVariable Long id) {
        return view(find(id));
    }

    @PostMapping("/api/admin/resources")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    AdminView create(@Valid @RequestBody Details body, JwtAuthenticationToken token) {
        var resource = resources.saveAndFlush(new Resource(body.name().strip(), body.type(),
                body.location().strip(), body.capacity(), body.description().strip()));
        audit.record(CurrentUser.of(token), AuditAction.RESOURCE_CREATED, label(resource));
        return view(resource);
    }

    @PutMapping("/api/admin/resources/{id}")
    @Transactional
    AdminView update(@PathVariable Long id, @Valid @RequestBody Details body, JwtAuthenticationToken token) {
        var resource = find(id);
        if (body.version() == null || resource.getVersion() != body.version()) {
            throw new OptimisticLockingFailureException("stale resource " + id);
        }
        boolean wasActive = resource.isActive();
        resource.change(body.name().strip(), body.type(), body.location().strip(), body.capacity(),
                body.description().strip(), body.active());
        // Saving what is already there leaves the version alone, and there is nothing to record.
        resources.flush();
        if (resource.getVersion() == body.version()) {
            return view(resource);
        }
        var action = wasActive == body.active() ? AuditAction.RESOURCE_UPDATED
                : body.active() ? AuditAction.RESOURCE_REACTIVATED : AuditAction.RESOURCE_DEACTIVATED;
        audit.record(CurrentUser.of(token), action, label(resource));
        return view(resource);
    }

    private Resource find(Long id) {
        return resources.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "That resource does not exist."));
    }

    private AdminView view(Resource r) {
        return new AdminView(ResourceView.of(r), bookings.countUpcoming(r.getId(), clock.instant()));
    }

    private static String label(Resource r) {
        return r.getName() + " (#" + r.getId() + ")";
    }
}
