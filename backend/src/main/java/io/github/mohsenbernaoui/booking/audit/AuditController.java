package io.github.mohsenbernaoui.booking.audit;

import jakarta.persistence.criteria.Predicate;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Read only on purpose: there is no way to edit or delete an entry. */
@RestController
class AuditController {

    private static final int PAGE_SIZE = 20;

    record Entry(Long id, String actor, String username, AuditAction action, String target, Instant occurredAt) {
    }

    record Page(List<Entry> items, int page, int size, long total) {
    }

    private final AuditRepository entries;

    AuditController(AuditRepository entries) {
        this.entries = entries;
    }

    @GetMapping("/api/admin/audit")
    Page search(@RequestParam(required = false) String actor,
            @RequestParam(required = false) AuditAction action,
            @RequestParam(required = false) Instant from,
            @RequestParam(required = false) Instant to,
            @RequestParam(defaultValue = "0") int page) {
        Specification<AuditEntry> spec = (entry, query, cb) -> {
            var where = new ArrayList<Predicate>();
            if (actor != null && !actor.isBlank()) {
                String like = actor.strip().toLowerCase(Locale.ROOT)
                        .replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
                where.add(cb.or(cb.like(cb.lower(entry.get("actorName")), "%" + like + "%", '\\'),
                        cb.like(cb.lower(entry.get("actorUsername")), "%" + like + "%", '\\')));
            }
            if (action != null) {
                where.add(cb.equal(entry.get("action"), action));
            }
            if (from != null) {
                where.add(cb.greaterThanOrEqualTo(entry.get("occurredAt"), from));
            }
            if (to != null) {
                where.add(cb.lessThan(entry.get("occurredAt"), to));
            }
            return cb.and(where.toArray(Predicate[]::new));
        };
        int index = Math.max(0, Math.min(page, Integer.MAX_VALUE / PAGE_SIZE));
        var found = entries.findAll(spec,
                PageRequest.of(index, PAGE_SIZE, Sort.by(Sort.Direction.DESC, "occurredAt", "id")));
        return new Page(found.map(e -> new Entry(e.getId(), e.getActorName(), e.getActorUsername(),
                e.getAction(), e.getTarget(), e.getOccurredAt())).getContent(), index, PAGE_SIZE, found.getTotalElements());
    }
}
