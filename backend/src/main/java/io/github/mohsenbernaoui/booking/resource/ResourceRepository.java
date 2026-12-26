package io.github.mohsenbernaoui.booking.resource;

import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface ResourceRepository extends JpaRepository<Resource, Long> {

    /** Shared while booking, so a resource cannot be deactivated halfway through. */
    @Lock(LockModeType.PESSIMISTIC_READ)
    @Query("select r from Resource r where r.id = :id")
    Optional<Resource> lockForBooking(Long id);

    List<Resource> findAllByOrderByName();

    List<Resource> findByActiveTrueOrderByName();
}
