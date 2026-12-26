package io.github.mohsenbernaoui.booking.resource;

import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface ResourceRepository extends JpaRepository<Resource, Long> {

    /**
     * Makes bookings of one resource take turns, and stops it being deactivated halfway through one. A shared lock
     * is not enough: a burst of overlapping inserts then deadlocks on the exclusion constraint.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from Resource r where r.id = :id")
    Optional<Resource> lockForBooking(Long id);

    List<Resource> findAllByOrderByName();

    List<Resource> findByActiveTrueOrderByName();
}
