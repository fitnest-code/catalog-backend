package az.fitnest.catalog.repository;

import az.fitnest.catalog.model.entity.ReservationAuditLog;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface ReservationAuditLogRepository extends JpaRepository<ReservationAuditLog, Long> {
    List<ReservationAuditLog> findByReservationIdOrderByCreatedDateDesc(Long reservationId);

    /** Rows an admin wrote have no user id, so they are found through the reservation: call before those are deleted. */
    @Modifying
    @Query("DELETE FROM ReservationAuditLog l WHERE l.userId = :userId "
            + "OR l.reservationId IN (SELECT r.id FROM Reservation r WHERE r.userId = :userId)")
    void deleteByUserId(@Param("userId") Long userId);
}
