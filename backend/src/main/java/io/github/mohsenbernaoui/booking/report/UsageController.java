package io.github.mohsenbernaoui.booking.report;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** How much each resource was used, counting bookings that started in the last days. Administrators only. */
@RestController
class UsageController {

    record Usage(long id, String name, String type, String location, boolean active, long bookings, double hours,
            long noShows, long cancelled) {
    }

    private final JdbcClient db;
    private final Clock clock;

    UsageController(JdbcClient db, Clock clock) {
        this.db = db;
        this.clock = clock;
    }

    @GetMapping("/api/admin/usage")
    List<Usage> usage(@RequestParam(defaultValue = "30") int days) {
        Instant now = clock.instant();
        Instant since = now.minus(Duration.ofDays(Math.max(1, Math.min(days, 365))));
        return db.sql("""
                        select r.id, r.name, r.type, r.location, r.active,
                               count(b.id) filter (where b.status = 'CONFIRMED') as bookings,
                               coalesce(sum(extract(epoch from b.ends_at - b.starts_at))
                                        filter (where b.status = 'CONFIRMED'), 0) / 3600 as hours,
                               count(b.id) filter (where b.status = 'RELEASED') as no_shows,
                               count(b.id) filter (where b.status = 'CANCELLED') as cancelled
                        from resource r
                        left join booking b on b.resource_id = r.id and b.starts_at >= ? and b.starts_at < ?
                        group by r.id
                        order by hours desc, r.name""")
                .params(Timestamp.from(since), Timestamp.from(now))
                .query((rs, row) -> new Usage(rs.getLong("id"), rs.getString("name"), rs.getString("type"),
                        rs.getString("location"), rs.getBoolean("active"), rs.getLong("bookings"),
                        Math.round(rs.getDouble("hours") * 10) / 10.0, rs.getLong("no_shows"),
                        rs.getLong("cancelled")))
                .list();
    }
}
