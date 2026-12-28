package io.github.mohsenbernaoui.booking.booking;

import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface BookingRepository extends JpaRepository<Booking, Long> {

    @Query("select b.resource.id from Booking b where b.id = :id")
    Optional<Long> resourceIdOf(Long id);

    @Query("""
            select distinct b.resource.id from Booking b
            where b.status = 'CONFIRMED' and b.checkedInAt is null and b.startsAt <= :cutoff
            order by b.resource.id""")
    List<Long> resourcesOverdueForCheckIn(Instant cutoff);

    /** Like {@link #lockOrganiser}, but answers false rather than waiting. */
    @Query(value = "select pg_try_advisory_xact_lock(hashtextextended(:organiserId, 0))", nativeQuery = true)
    boolean tryLockOrganiser(String organiserId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select b from Booking b where b.id = :id")
    Optional<Booking> lockById(Long id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select b from Booking b where b.status = 'CONFIRMED' and b.checkedInAt is null and b.startsAt <= :cutoff")
    List<Booking> lockOverdueForCheckIn(Instant cutoff);

    /** This occurrence of a series and the later ones that have not ended. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            select b from Booking b
            where b.seriesId = :seriesId and b.status = 'CONFIRMED' and b.startsAt >= :from and b.endsAt > :now
            order by b.startsAt""")
    List<Booking> lockSeries(UUID seriesId, Instant from, Instant now);

    @Query("""
            select count(b) > 0 from Booking b
            where b.resource.id = :resourceId and b.status = 'CONFIRMED' and b.startsAt < :to and b.endsAt > :from""")
    boolean isTaken(Long resourceId, Instant from, Instant to);

    /** Held to the end of the transaction, so one person's requests cannot all pass the cap together. */
    @Query(value = "select cast(pg_advisory_xact_lock(hashtextextended(:organiserId, 0)) as text)", nativeQuery = true)
    String lockOrganiser(String organiserId);

    boolean existsByResourceIdAndOrganiserIdAndStatusAndStartsAtBeforeAndEndsAtAfter(Long resourceId,
            String organiserId, BookingStatus status, Instant end, Instant start);

    long countByOrganiserIdAndStatusAndEndsAtAfter(String organiserId, BookingStatus status, Instant now);

    /** Confirmed bookings that touch the window. */
    @Query("""
            select b from Booking b join fetch b.resource
            where b.status = 'CONFIRMED' and b.startsAt < :to and b.endsAt > :from
            order by b.startsAt""")
    List<Booking> findConfirmedBetween(Instant from, Instant to);

    @Query("""
            select count(b) from Booking b
            where b.resource.id = :resourceId and b.status = 'CONFIRMED' and b.endsAt > :now""")
    long countUpcoming(Long resourceId, Instant now);

    @EntityGraph(attributePaths = "resource")
    Page<Booking> findByEndsAtAfterAndStatus(Instant now, BookingStatus status, Pageable page);

    @EntityGraph(attributePaths = "resource")
    Page<Booking> findByOrganiserIdAndEndsAtAfterAndStatus(String organiserId, Instant now, BookingStatus status,
            Pageable page);

    /** Finished bookings somebody either turned up to or did not, oldest first. */
    @Query("""
            select b from Booking b join fetch b.resource
            where b.startsAt > :since and (b.status = 'RELEASED'
                  or (b.status = 'CONFIRMED' and b.checkedInAt is not null and b.endsAt <= :now))
            order by b.startsAt""")
    List<Booking> findOutcomes(Instant since, Instant now);

    /** Past means over, cancelled or released. */
    @EntityGraph(attributePaths = "resource")
    @Query("select b from Booking b where b.endsAt <= :now or b.status <> 'CONFIRMED'")
    Page<Booking> findHistory(Instant now, Pageable page);

    @EntityGraph(attributePaths = "resource")
    @Query("""
            select b from Booking b
            where b.organiserId = :organiserId and (b.endsAt <= :now or b.status <> 'CONFIRMED')""")
    Page<Booking> findHistoryOf(String organiserId, Instant now, Pageable page);
}
