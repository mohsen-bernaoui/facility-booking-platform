package io.github.mohsenbernaoui.booking.audit;

import io.github.mohsenbernaoui.booking.security.CurrentUser;
import java.time.Clock;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Component
public class AuditLog {

    private final AuditRepository entries;
    private final Clock clock;

    public AuditLog(AuditRepository entries, Clock clock) {
        this.entries = entries;
        this.clock = clock;
    }

    /** Must join the transaction that makes the change: both are saved, or neither. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void record(CurrentUser actor, AuditAction action, String target) {
        entries.save(new AuditEntry(actor.id(), actor.name(), action, target, clock.instant()));
    }
}
