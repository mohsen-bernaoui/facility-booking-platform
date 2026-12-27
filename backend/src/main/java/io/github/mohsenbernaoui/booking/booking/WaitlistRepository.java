package io.github.mohsenbernaoui.booking.booking;

import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.List;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

interface WaitlistRepository extends JpaRepository<WaitlistEntry, Long> {

    /** Those waiting for any part of the window, longest waiting first. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            select w from WaitlistEntry w
            where w.resource.id = :resourceId and w.startsAt < :to and w.endsAt > :from and w.endsAt > :now
            order by w.createdAt, w.id""")
    List<WaitlistEntry> lockWaitingFor(Long resourceId, Instant from, Instant to, Instant now);

    @EntityGraph(attributePaths = "resource")
    List<WaitlistEntry> findByOrganiserIdAndEndsAtAfterOrderByStartsAt(String organiserId, Instant now);

    boolean existsByResourceIdAndOrganiserIdAndStartsAtAndEndsAt(Long resourceId, String organiserId, Instant startsAt,
            Instant endsAt);
}
