package az.fitnest.catalog.repository;

import az.fitnest.catalog.model.entity.GymEntranceHistory;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface GymEntranceHistoryRepository extends JpaRepository<GymEntranceHistory, Long> {
    List<GymEntranceHistory> findByGymIdOrderByScanDateDesc(Long gymId);
    List<GymEntranceHistory> findAllByUserIdOrderByScanDateDesc(Long userId);
    List<GymEntranceHistory> findByGymIdAndScanDateBetweenOrderByScanDateDesc(Long gymId, java.time.LocalDateTime startDate, java.time.LocalDateTime endDate);
    void deleteByGymId(Long gymId);
    void deleteByUserId(Long userId);
    boolean existsByGymId(Long gymId);
    boolean existsByUserIdAndGymIdAndStatusInAndScanDateBetween(
            Long userId, Long gymId, List<String> statuses, java.time.LocalDateTime start, java.time.LocalDateTime end);

    java.util.Optional<az.fitnest.catalog.model.entity.GymEntranceHistory> findFirstByUserIdAndGymIdAndStatusInAndScanDateBetweenOrderByScanDateDesc(
            Long userId, Long gymId, List<String> statuses, java.time.LocalDateTime start, java.time.LocalDateTime end);

    java.util.Optional<GymEntranceHistory> findFirstByUserIdAndGymIdAndStatusInAndCategoryIdIsNotNullOrderByScanDateDesc(
            Long userId, Long gymId, List<String> statuses);

    java.util.Optional<GymEntranceHistory> findFirstByUserIdAndStatusInAndScanDateAfterOrderByScanDateDesc(
            Long userId, List<String> statuses, java.time.LocalDateTime after);

    /** The one definition of a successful scan (same as AdminGymEntryService.SUCCESS): eligible / uğurlu, any case. */
    @org.springframework.data.jpa.repository.Query(
            "SELECT COUNT(h.id) FROM GymEntranceHistory h WHERE lower(h.status) IN ('eligible', 'uğurlu') " +
            "AND h.scanDate BETWEEN :start AND :end")
    long countSuccessfulBetween(
            @org.springframework.data.repository.query.Param("start") java.time.LocalDateTime start,
            @org.springframework.data.repository.query.Param("end") java.time.LocalDateTime end);

    @org.springframework.data.jpa.repository.Query("SELECT h.gymId, h.packageId, COUNT(h.id), SUM(h.amount) " +
            "FROM GymEntranceHistory h " +
            "WHERE lower(h.status) IN ('eligible', 'uğurlu') AND h.scanDate BETWEEN :start AND :end " +
            "GROUP BY h.gymId, h.packageId")
    List<Object[]> getGymPaymentsReport(@org.springframework.data.repository.query.Param("start") java.time.LocalDateTime start, @org.springframework.data.repository.query.Param("end") java.time.LocalDateTime end);

    /** Dashboard obligations: per-gym totals (parallel to gym-payments report). */
    @org.springframework.data.jpa.repository.Query(
            "SELECT h.gymId, COUNT(h.id), COALESCE(SUM(h.amount), 0) " +
            "FROM GymEntranceHistory h " +
            "WHERE lower(h.status) IN ('eligible', 'uğurlu') AND h.scanDate BETWEEN :start AND :end AND h.userId NOT IN :excluded " +
            "GROUP BY h.gymId " +
            "ORDER BY SUM(h.amount) DESC")
    List<Object[]> aggregateObligationsByGym(
            @org.springframework.data.repository.query.Param("start") java.time.LocalDateTime start,
            @org.springframework.data.repository.query.Param("end") java.time.LocalDateTime end,
            @org.springframework.data.repository.query.Param("excluded") List<Long> excluded);

    /** Dashboard top gyms: scans, unique users, amount. */
    @org.springframework.data.jpa.repository.Query(
            "SELECT h.gymId, COUNT(h.id), COUNT(DISTINCT h.userId), COALESCE(SUM(h.amount), 0) " +
            "FROM GymEntranceHistory h " +
            "WHERE lower(h.status) IN ('eligible', 'uğurlu') AND h.scanDate BETWEEN :start AND :end AND h.userId NOT IN :excluded " +
            "GROUP BY h.gymId " +
            "ORDER BY COUNT(h.id) DESC")
    List<Object[]> aggregateTopGymsByScans(
            @org.springframework.data.repository.query.Param("start") java.time.LocalDateTime start,
            @org.springframework.data.repository.query.Param("end") java.time.LocalDateTime end,
            @org.springframework.data.repository.query.Param("excluded") List<Long> excluded);

    /** Daily obligation amount sparkline. */
    @org.springframework.data.jpa.repository.Query(
            "SELECT CAST(h.scanDate AS LocalDate), COALESCE(SUM(h.amount), 0) " +
            "FROM GymEntranceHistory h " +
            "WHERE lower(h.status) IN ('eligible', 'uğurlu') AND h.scanDate BETWEEN :start AND :end AND h.userId NOT IN :excluded " +
            "GROUP BY CAST(h.scanDate AS LocalDate) " +
            "ORDER BY CAST(h.scanDate AS LocalDate)")
    List<Object[]> sumObligationByDay(
            @org.springframework.data.repository.query.Param("start") java.time.LocalDateTime start,
            @org.springframework.data.repository.query.Param("end") java.time.LocalDateTime end,
            @org.springframework.data.repository.query.Param("excluded") List<Long> excluded);

    /** Daily successful QR scan sparkline. */
    @org.springframework.data.jpa.repository.Query(
            "SELECT CAST(h.scanDate AS LocalDate), COUNT(h.id) " +
            "FROM GymEntranceHistory h " +
            "WHERE lower(h.status) IN ('eligible', 'uğurlu') " +
            "AND h.scanDate BETWEEN :start AND :end AND h.userId NOT IN :excluded " +
            "GROUP BY CAST(h.scanDate AS LocalDate) " +
            "ORDER BY CAST(h.scanDate AS LocalDate)")
    List<Object[]> countScansByDay(
            @org.springframework.data.repository.query.Param("start") java.time.LocalDateTime start,
            @org.springframework.data.repository.query.Param("end") java.time.LocalDateTime end,
            @org.springframework.data.repository.query.Param("excluded") List<Long> excluded);

    /** Dashboard: user, moment and price of every entry these customers made. */
    @org.springframework.data.jpa.repository.Query(
            "SELECT h.userId, h.scanDate, COALESCE(h.amount, 0) FROM GymEntranceHistory h " +
            "WHERE lower(h.status) IN ('eligible', 'uğurlu') AND h.userId IN :userIds")
    List<Object[]> findEntriesOf(@org.springframework.data.repository.query.Param("userIds") java.util.Collection<Long> userIds);

    List<GymEntranceHistory> findByUserIdAndGymIdAndPaymentTypeInOrderByScanDateDesc(
            Long userId, Long gymId, List<String> paymentTypes, org.springframework.data.domain.Limit limit);

    void deleteByGymIdAndPackageId(Long gymId, Long packageId);
    void deleteByGymIdAndPackageIdIsNull(Long gymId);

    void deleteByIdInAndGymId(List<Long> ids, Long gymId);
}
