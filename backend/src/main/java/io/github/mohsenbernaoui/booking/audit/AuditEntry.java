package io.github.mohsenbernaoui.booking.audit;

import io.github.mohsenbernaoui.booking.security.CurrentUser;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import java.time.Instant;
import org.hibernate.annotations.Immutable;

@Entity
@Immutable
public class AuditEntry {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private String actorId;
    private String actorUsername;
    private String actorName;
    @Enumerated(EnumType.STRING)
    private AuditAction action;
    private String target;
    private Instant occurredAt;

    protected AuditEntry() {
    }

    AuditEntry(CurrentUser actor, AuditAction action, String target, Instant occurredAt) {
        this.actorId = actor.id();
        this.actorUsername = actor.username();
        this.actorName = actor.name();
        this.action = action;
        this.target = target;
        this.occurredAt = occurredAt;
    }

    public Long getId() { return id; }
    public String getActorUsername() { return actorUsername; }
    public String getActorName() { return actorName; }
    public AuditAction getAction() { return action; }
    public String getTarget() { return target; }
    public Instant getOccurredAt() { return occurredAt; }
}
