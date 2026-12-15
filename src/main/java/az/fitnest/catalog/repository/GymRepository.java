package az.fitnest.catalog.repository;

import az.fitnest.catalog.model.entity.Category;
import az.fitnest.catalog.model.entity.Gym;
import az.fitnest.catalog.model.enums.GymStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

@Repository
public interface GymRepository
        extends JpaRepository<Gym, Long>, org.springframework.data.jpa.repository.JpaSpecificationExecutor<Gym> {

    public List<Gym> findByAddressLatitudeBetweenAndAddressLongitudeBetween(Double var1, Double var2, Double var3, Double var4);

    @org.springframework.data.jpa.repository.Query(value = "SELECT * FROM gyms WHERE latitude BETWEEN :minLat AND :maxLat AND longitude BETWEEN :minLng AND :maxLng " +
            "ORDER BY (6371 * acos(least(1, cos(radians(:userLat)) * cos(radians(latitude)) * cos(radians(longitude) - radians(:userLng)) + sin(radians(:userLat)) * sin(radians(latitude))))) ASC",
            countQuery = "SELECT count(*) FROM gyms WHERE latitude BETWEEN :minLat AND :maxLat AND longitude BETWEEN :minLng AND :maxLng", nativeQuery = true)
    public org.springframework.data.domain.Page<Gym> findClosestGyms(
            @org.springframework.data.repository.query.Param("minLat") Double minLat,
            @org.springframework.data.repository.query.Param("maxLat") Double maxLat,
            @org.springframework.data.repository.query.Param("minLng") Double minLng,
            @org.springframework.data.repository.query.Param("maxLng") Double maxLng,
            @org.springframework.data.repository.query.Param("userLat") Double userLat,
            @org.springframework.data.repository.query.Param("userLng") Double userLng,
            org.springframework.data.domain.Pageable pageable);

    @org.springframework.data.jpa.repository.Query(value = "SELECT * FROM gyms " +
            "ORDER BY (6371 * acos(least(1, cos(radians(:userLat)) * cos(radians(latitude)) * cos(radians(longitude) - radians(:userLng)) + sin(radians(:userLat)) * sin(radians(latitude))))) ASC",
            countQuery = "SELECT count(*) FROM gyms", nativeQuery = true)
    public org.springframework.data.domain.Page<Gym> findAllClosest(
            @org.springframework.data.repository.query.Param("userLat") Double userLat,
            @org.springframework.data.repository.query.Param("userLng") Double userLng,
            org.springframework.data.domain.Pageable pageable);

    @org.springframework.data.jpa.repository.Query(value = "SELECT * FROM gyms WHERE (LOWER(name) LIKE LOWER(CONCAT('%', CAST(:q AS text), '%')) OR LOWER(description) LIKE LOWER(CONCAT('%', CAST(:q AS text), '%')) OR LOWER(address_text) LIKE LOWER(CONCAT('%', CAST(:q AS text), '%'))) " +
            "ORDER BY (6371 * acos(least(1, cos(radians(:userLat)) * cos(radians(latitude)) * cos(radians(longitude) - radians(:userLng)) + sin(radians(:userLat)) * sin(radians(latitude))))) ASC",
            countQuery = "SELECT count(*) FROM gyms WHERE (LOWER(name) LIKE LOWER(CONCAT('%', CAST(:q AS text), '%')) OR LOWER(description) LIKE LOWER(CONCAT('%', CAST(:q AS text), '%')) OR LOWER(address_text) LIKE LOWER(CONCAT('%', CAST(:q AS text), '%')))", nativeQuery = true)
    public org.springframework.data.domain.Page<Gym> searchClosest(
            @org.springframework.data.repository.query.Param("q") String q,
            @org.springframework.data.repository.query.Param("userLat") Double userLat,
            @org.springframework.data.repository.query.Param("userLng") Double userLng,
            org.springframework.data.domain.Pageable pageable);

    @org.springframework.data.jpa.repository.Query("SELECT w FROM Gym g JOIN g.generalWorkHours w WHERE g.id = :gymId")
    public List<az.fitnest.catalog.model.entity.GymWorkHour> findGeneralWorkHoursByGymId(
            @org.springframework.data.repository.query.Param("gymId") Long gymId);

    @org.springframework.data.jpa.repository.EntityGraph(attributePaths = {"address", "mainCategories", "subCategories", "subscriptions", "subscriptions.supportedServices", "rooms", "rooms.images", "rooms.category", "descriptions", "generalWorkHours", "workHoursWoman", "workHoursMan", "restDays"})
    public Optional<Gym> findWithDetailsById(Long id);

    /** Access-hours only needs work hours + rest days — avoid the full admin/detail graph. */
    @org.springframework.data.jpa.repository.EntityGraph(attributePaths = {"generalWorkHours", "restDays"})
    @Query("SELECT g FROM Gym g WHERE g.id = :id")
    Optional<Gym> findAccessHoursById(@org.springframework.data.repository.query.Param("id") Long id);

    long countByStatus(GymStatus status);

    @org.springframework.data.jpa.repository.EntityGraph(attributePaths = {
            "address",
            "mainCategories",
            "subCategories",
            "subscriptions",
            "subscriptions.supportedServices",
            "generalWorkHours",
            "workHoursWoman",
            "workHoursMan",
            "restDays"
    })
    Optional<Gym> findAboutDetailById(Long id);

    @org.springframework.data.jpa.repository.Query("SELECT g FROM Gym g WHERE (LOWER(g.name) LIKE LOWER(CONCAT('%', CAST(:q AS string), '%')) OR LOWER(g.description) LIKE LOWER(CONCAT('%', CAST(:q AS string), '%')) OR LOWER(g.address.addressText) LIKE LOWER(CONCAT('%', CAST(:q AS string), '%')))")
    public org.springframework.data.domain.Page<Gym> findByNameOrDescriptionContainingIgnoreCase(
            @org.springframework.data.repository.query.Param("q") String q,
            org.springframework.data.domain.Pageable pageable);

    @org.springframework.data.jpa.repository.Query("SELECT g FROM Gym g WHERE EXISTS (SELECT mc FROM g.mainCategories mc WHERE mc.id = :categoryId) OR EXISTS (SELECT sc FROM g.subCategories sc WHERE sc.id = :categoryId)")
    public org.springframework.data.domain.Page<Gym> findByCategory(
            @org.springframework.data.repository.query.Param("categoryId") Long categoryId,
            org.springframework.data.domain.Pageable pageable);

    @org.springframework.data.jpa.repository.Query("SELECT COUNT(g) > 0 FROM Gym g WHERE EXISTS (SELECT mc FROM g.mainCategories mc WHERE mc.id = :categoryId) OR EXISTS (SELECT sc FROM g.subCategories sc WHERE sc.id = :categoryId)")
    public boolean existsByCategoryId(@org.springframework.data.repository.query.Param("categoryId") Long categoryId);

    @org.springframework.data.jpa.repository.Query("SELECT g FROM Gym g WHERE (LOWER(g.name) LIKE LOWER(CONCAT('%', CAST(:q AS string), '%')) OR LOWER(g.description) LIKE LOWER(CONCAT('%', CAST(:q AS string), '%')) OR LOWER(g.address.addressText) LIKE LOWER(CONCAT('%', CAST(:q AS string), '%'))) AND EXISTS (SELECT mc FROM g.mainCategories mc WHERE mc.id = :categoryId)")
    public org.springframework.data.domain.Page<Gym> findByNameOrDescriptionContainingIgnoreCaseAndCategory(
            @org.springframework.data.repository.query.Param("q") String q,
            @org.springframework.data.repository.query.Param("categoryId") Long categoryId,
            org.springframework.data.domain.Pageable pageable);

    @org.springframework.data.jpa.repository.Query(value = "SELECT g.* FROM gyms g JOIN gym_main_categories gmc ON g.id = gmc.gym_id WHERE gmc.category_id = :categoryId " +
            "ORDER BY (6371 * acos(least(1, cos(radians(:userLat)) * cos(radians(g.latitude)) * cos(radians(g.longitude) - radians(:userLng)) + sin(radians(:userLat)) * sin(radians(g.latitude))))) ASC",
            countQuery = "SELECT count(*) FROM gyms g JOIN gym_main_categories gmc ON g.id = gmc.gym_id WHERE gmc.category_id = :categoryId", nativeQuery = true)
    public org.springframework.data.domain.Page<Gym> findByCategoryClosest(
            @org.springframework.data.repository.query.Param("categoryId") Long categoryId,
            @org.springframework.data.repository.query.Param("userLat") Double userLat,
            @org.springframework.data.repository.query.Param("userLng") Double userLng,
            org.springframework.data.domain.Pageable pageable);

    @org.springframework.data.jpa.repository.Query(value = "SELECT g.* FROM gyms g JOIN gym_main_categories gmc ON g.id = gmc.gym_id " +
            "WHERE (LOWER(g.name) LIKE LOWER(CONCAT('%', CAST(:q AS text), '%')) OR LOWER(g.description) LIKE LOWER(CONCAT('%', CAST(:q AS text), '%')) OR LOWER(g.address_text) LIKE LOWER(CONCAT('%', CAST(:q AS text), '%'))) " +
            "AND gmc.category_id = :categoryId " +
            "ORDER BY (6371 * acos(least(1, cos(radians(:userLat)) * cos(radians(g.latitude)) * cos(radians(g.longitude) - radians(:userLng)) + sin(radians(:userLat)) * sin(radians(g.latitude))))) ASC",
            countQuery = "SELECT count(*) FROM gyms g JOIN gym_main_categories gmc ON g.id = gmc.gym_id WHERE (LOWER(g.name) LIKE LOWER(CONCAT('%', CAST(:q AS text), '%')) OR LOWER(g.description) LIKE LOWER(CONCAT('%', CAST(:q AS text), '%')) OR LOWER(g.address_text) LIKE LOWER(CONCAT('%', CAST(:q AS text), '%'))) AND gmc.category_id = :categoryId", nativeQuery = true)
    public org.springframework.data.domain.Page<Gym> searchClosestWithCategory(
            @org.springframework.data.repository.query.Param("q") String q,
            @org.springframework.data.repository.query.Param("categoryId") Long categoryId,
            @org.springframework.data.repository.query.Param("userLat") Double userLat,
            @org.springframework.data.repository.query.Param("userLng") Double userLng,
            org.springframework.data.domain.Pageable pageable);

    @Query("SELECT g FROM Gym g WHERE " +
            "LOWER(g.name) LIKE LOWER(CONCAT('%', CAST(:q AS string), '%')) OR " +
            "LOWER(g.address.addressText) LIKE LOWER(CONCAT('%', CAST(:q AS string), '%')) OR " +
            "EXISTS (SELECT mc FROM g.mainCategories mc WHERE LOWER(mc.name) LIKE LOWER(CONCAT('%', CAST(:q AS string), '%')))")
    org.springframework.data.domain.Page<Gym> searchByNameAddressCategory(
            @org.springframework.data.repository.query.Param("q") String q,
            org.springframework.data.domain.Pageable pageable);

    @org.springframework.data.jpa.repository.Query(value = "SELECT cover_image_url FROM gyms WHERE cover_image_url IS NOT NULL " +
            "UNION ALL " +
            "SELECT qr_code_url FROM gyms WHERE qr_code_url IS NOT NULL " +
            "UNION ALL " +
            "SELECT profile_image_url FROM trainers WHERE profile_image_url IS NOT NULL " +
            "UNION ALL " +
            "SELECT picture_url FROM room_images WHERE picture_url IS NOT NULL " +
            "UNION ALL " +
            "SELECT url FROM gym_images WHERE url IS NOT NULL", nativeQuery = true)
    List<String> findAllGymRelatedFileUrls();

    @org.springframework.data.jpa.repository.Query("SELECT g.qrCodeUrl FROM Gym g WHERE g.id = :gymId")
    String findQrCodeUrlById(@org.springframework.data.repository.query.Param("gymId") Long gymId);

    @org.springframework.data.jpa.repository.Query("SELECT w FROM Gym g JOIN g.generalWorkHours w WHERE g.id IN :gymIds")
    public List<az.fitnest.catalog.model.entity.GymWorkHour> findAllGeneralWorkHoursByGymIds(
            @org.springframework.data.repository.query.Param("gymIds") List<Long> gymIds);

    @org.springframework.data.jpa.repository.Query(
            value = "SELECT g FROM Gym g " +
                    "WHERE (:hasSubscriptionFilter = false OR EXISTS (SELECT s FROM g.subscriptions s WHERE s.packageId IN :subscriptionIds))",
            countQuery = "SELECT count(g) FROM Gym g WHERE (:hasSubscriptionFilter = false OR EXISTS (SELECT s FROM g.subscriptions s WHERE s.packageId IN :subscriptionIds))"
    )
    org.springframework.data.domain.Page<Gym> findAllWithSpecificationFallback(
            @org.springframework.data.repository.query.Param("hasSubscriptionFilter") boolean hasSubscriptionFilter,
            @org.springframework.data.repository.query.Param("subscriptionIds") List<Long> subscriptionIds,
            org.springframework.data.domain.Pageable pageable);

    @org.springframework.data.jpa.repository.EntityGraph(attributePaths = {"mainCategories", "subscriptions", "subscriptions.supportedServices", "generalWorkHours"})
    @org.springframework.data.jpa.repository.Query(
            value = "SELECT g FROM Gym g " +
                    "WHERE (:hasSubscriptionFilter = false OR EXISTS (SELECT s FROM g.subscriptions s WHERE s.packageId IN :subscriptionIds)) " +
                    "AND (:categoryId IS NULL OR EXISTS (SELECT mc FROM g.mainCategories mc WHERE mc.id = :categoryId)) " +
                    "AND (:q IS NULL OR LOWER(g.name) LIKE LOWER(CONCAT('%', CAST(:q AS string), '%')) OR LOWER(g.description) LIKE LOWER(CONCAT('%', CAST(:q AS string), '%')) OR LOWER(g.address.addressText) LIKE LOWER(CONCAT('%', CAST(:q AS string), '%')))"
    )
    org.springframework.data.domain.Page<Gym> findAllGymsWithFilters(
            @org.springframework.data.repository.query.Param("q") String q,
            @org.springframework.data.repository.query.Param("categoryId") Long categoryId,
            @org.springframework.data.repository.query.Param("hasSubscriptionFilter") boolean hasSubscriptionFilter,
            @org.springframework.data.repository.query.Param("subscriptionIds") List<Long> subscriptionIds,
            org.springframework.data.domain.Pageable pageable);

    @org.springframework.data.jpa.repository.Query(
            value = "SELECT g.id FROM Gym g " +
                    "WHERE g.status = az.fitnest.catalog.model.enums.GymStatus.ACTIVE " +
                    "AND (:hasSubscriptionFilter = false OR EXISTS (SELECT s FROM g.subscriptions s WHERE s.packageId IN :subscriptionIds)) " +
                    "AND (:categoryId IS NULL OR EXISTS (SELECT mc FROM g.mainCategories mc WHERE mc.id = :categoryId)) " +
                    "AND (:q IS NULL OR LOWER(g.name) LIKE LOWER(CONCAT('%', CAST(:q AS string), '%')) OR LOWER(g.description) LIKE LOWER(CONCAT('%', CAST(:q AS string), '%')) OR LOWER(g.address.addressText) LIKE LOWER(CONCAT('%', CAST(:q AS string), '%')))"
    )
    org.springframework.data.domain.Page<Long> findGymIdsWithFilters(
            @org.springframework.data.repository.query.Param("q") String q,
            @org.springframework.data.repository.query.Param("categoryId") Long categoryId,
            @org.springframework.data.repository.query.Param("hasSubscriptionFilter") boolean hasSubscriptionFilter,
            @org.springframework.data.repository.query.Param("subscriptionIds") List<Long> subscriptionIds,
            org.springframework.data.domain.Pageable pageable);

    @org.springframework.data.jpa.repository.Query(
            value = "SELECT DISTINCT g.* FROM gyms g " +
                    "LEFT JOIN gym_subscriptions gs ON g.id = gs.gym_id " +
                    "LEFT JOIN gym_main_categories gmc ON g.id = gmc.gym_id " +
                    "WHERE (:hasSubscriptionFilter = false OR gs.package_id IN :subscriptionIds) " +
                    "AND (:categoryId IS NULL OR gmc.category_id = :categoryId) " +
                    "AND (:q IS NULL OR LOWER(g.name) LIKE LOWER(CONCAT('%', CAST(:q AS text), '%')) OR LOWER(g.description) LIKE LOWER(CONCAT('%', CAST(:q AS text), '%')) OR LOWER(g.address_text) LIKE LOWER(CONCAT('%', CAST(:q AS text), '%'))) " +
                    "ORDER BY (6371 * acos(least(1, cos(radians(:userLat)) * cos(radians(g.latitude)) * cos(radians(g.longitude) - radians(:userLng)) + sin(radians(:userLat)) * sin(radians(g.latitude))))) ASC",
            countQuery = "SELECT count(DISTINCT g.id) FROM gyms g " +
                    "LEFT JOIN gym_subscriptions gs ON g.id = gs.gym_id " +
                    "LEFT JOIN gym_main_categories gmc ON g.id = gmc.gym_id " +
                    "WHERE (:hasSubscriptionFilter = false OR gs.package_id IN :subscriptionIds) " +
                    "AND (:categoryId IS NULL OR gmc.category_id = :categoryId) " +
                    "AND (:q IS NULL OR LOWER(g.name) LIKE LOWER(CONCAT('%', CAST(:q AS text), '%')) OR LOWER(g.description) LIKE LOWER(CONCAT('%', CAST(:q AS text), '%')) OR LOWER(g.address_text) LIKE LOWER(CONCAT('%', CAST(:q AS text), '%')))",
            nativeQuery = true
    )
    org.springframework.data.domain.Page<Gym> findAllClosestWithFiltersNative(
            @org.springframework.data.repository.query.Param("q") String q,
            @org.springframework.data.repository.query.Param("categoryId") Long categoryId,
            @org.springframework.data.repository.query.Param("hasSubscriptionFilter") boolean hasSubscriptionFilter,
            @org.springframework.data.repository.query.Param("subscriptionIds") List<Long> subscriptionIds,
            @org.springframework.data.repository.query.Param("userLat") Double userLat,
            @org.springframework.data.repository.query.Param("userLng") Double userLng,
            org.springframework.data.domain.Pageable pageable);

    @org.springframework.data.jpa.repository.Query(
            value = "SELECT g.id FROM gyms g " +
                    "LEFT JOIN gym_subscriptions gs ON g.id = gs.gym_id " +
                    "LEFT JOIN gym_main_categories gmc ON g.id = gmc.gym_id " +
                    "WHERE g.status = 'ACTIVE' " +
                    "AND (:hasSubscriptionFilter = false OR gs.package_id IN :subscriptionIds) " +
                    "AND (:categoryId IS NULL OR gmc.category_id = :categoryId) " +
                    "AND (:q IS NULL OR LOWER(g.name) LIKE LOWER(CONCAT('%', CAST(:q AS text), '%')) OR LOWER(g.description) LIKE LOWER(CONCAT('%', CAST(:q AS text), '%')) OR LOWER(g.address_text) LIKE LOWER(CONCAT('%', CAST(:q AS text), '%'))) " +
                    "GROUP BY g.id, g.latitude, g.longitude " +
                    "ORDER BY (6371 * acos(least(1, cos(radians(:userLat)) * cos(radians(g.latitude)) * cos(radians(g.longitude) - radians(:userLng)) + sin(radians(:userLat)) * sin(radians(g.latitude))))) ASC",
            countQuery = "SELECT count(DISTINCT g.id) FROM gyms g " +
                    "LEFT JOIN gym_subscriptions gs ON g.id = gs.gym_id " +
                    "LEFT JOIN gym_main_categories gmc ON g.id = gmc.gym_id " +
                    "WHERE g.status = 'ACTIVE' " +
                    "AND (:hasSubscriptionFilter = false OR gs.package_id IN :subscriptionIds) " +
                    "AND (:categoryId IS NULL OR gmc.category_id = :categoryId) " +
                    "AND (:q IS NULL OR LOWER(g.name) LIKE LOWER(CONCAT('%', CAST(:q AS text), '%')) OR LOWER(g.description) LIKE LOWER(CONCAT('%', CAST(:q AS text), '%')) OR LOWER(g.address_text) LIKE LOWER(CONCAT('%', CAST(:q AS text), '%')))",
            nativeQuery = true
    )
    org.springframework.data.domain.Page<Long> findAllClosestWithFiltersNativeIds(
            @org.springframework.data.repository.query.Param("q") String q,
            @org.springframework.data.repository.query.Param("categoryId") Long categoryId,
            @org.springframework.data.repository.query.Param("hasSubscriptionFilter") boolean hasSubscriptionFilter,
            @org.springframework.data.repository.query.Param("subscriptionIds") List<Long> subscriptionIds,
            @org.springframework.data.repository.query.Param("userLat") Double userLat,
            @org.springframework.data.repository.query.Param("userLng") Double userLng,
            org.springframework.data.domain.Pageable pageable);

    @org.springframework.data.jpa.repository.EntityGraph(attributePaths = {"mainCategories", "subCategories", "subscriptions", "subscriptions.supportedServices", "generalWorkHours"})
    public List<Gym> findWithListDetailsByIdIn(List<Long> ids);

    /**
     * Lightweight hydrate for pre-purchase home-gym rule evaluation: only subscriptions
     * are needed to derive minTier before the page is mapped to list-detail DTOs.
     */
    @org.springframework.data.jpa.repository.EntityGraph(attributePaths = {"subscriptions"})
    @Query("SELECT g FROM Gym g WHERE g.id IN :ids")
    List<Gym> findWithSubscriptionsByIdIn(
            @org.springframework.data.repository.query.Param("ids") Collection<Long> ids);

    @org.springframework.data.jpa.repository.Query("SELECT mc, COUNT(g.id) FROM Gym g JOIN g.mainCategories mc GROUP BY mc")
    List<Object[]> countGymsByCategory();

    @org.springframework.data.jpa.repository.Query("SELECT s.packageId, COUNT(DISTINCT s.gym.id) FROM GymSubscription s WHERE s.gym.status = az.fitnest.catalog.model.enums.GymStatus.ACTIVE GROUP BY s.packageId")
    List<Object[]> countGymsBySubscriptionPackageId();

    @org.springframework.data.jpa.repository.Query("SELECT COUNT(DISTINCT s.gym.id) FROM GymSubscription s WHERE s.packageId = :packageId AND s.gym.status = az.fitnest.catalog.model.enums.GymStatus.ACTIVE")
    long countActiveGymsByPackageId(@org.springframework.data.repository.query.Param("packageId") Long packageId);

    @org.springframework.data.jpa.repository.Query("SELECT COUNT(g) FROM Gym g WHERE " +
            "(:categoryId IS NULL OR EXISTS (SELECT mc FROM g.mainCategories mc WHERE mc.id = :categoryId) OR EXISTS (SELECT sc FROM g.subCategories sc WHERE sc.id = :categoryId)) AND " +
            "(:subscriptionId IS NULL OR EXISTS (SELECT s FROM g.subscriptions s WHERE s.packageId = :subscriptionId)) AND " +
            "(:newThreshold IS NULL OR g.createdDate > :newThreshold)")
    long countGymsWithFilters(
            @org.springframework.data.repository.query.Param("categoryId") Long categoryId,
            @org.springframework.data.repository.query.Param("subscriptionId") Long subscriptionId,
            @org.springframework.data.repository.query.Param("newThreshold") java.time.LocalDateTime newThreshold);

    long countByCreatedDateAfter(java.time.LocalDateTime date);

    @org.springframework.data.jpa.repository.Query("SELECT COUNT(g) FROM Gym g WHERE g.workHoursWoman IS NOT EMPTY")
    long countGymsWithWorkHoursWoman();

    @org.springframework.data.jpa.repository.Query("SELECT COUNT(g) FROM Gym g WHERE g.workHoursMan IS NOT EMPTY")
    long countGymsWithWorkHoursMan();

    @org.springframework.data.jpa.repository.Query(
            value = "SELECT g.id FROM Gym g " +
                    "WHERE g.status = az.fitnest.catalog.model.enums.GymStatus.ACTIVE " +
                    "AND (:hasSubscriptionFilter = false OR EXISTS (SELECT s FROM g.subscriptions s WHERE s.packageId IN :subscriptionIds)) " +
                    "AND (:categoryId IS NULL OR EXISTS (SELECT mc FROM g.mainCategories mc WHERE mc.id = :categoryId) OR EXISTS (SELECT sc FROM g.subCategories sc WHERE sc.id = :categoryId)) " +
                    "AND (:q IS NULL OR LOWER(g.name) LIKE LOWER(CONCAT('%', CAST(:q AS string), '%')) OR LOWER(g.description) LIKE LOWER(CONCAT('%', CAST(:q AS string), '%')) OR LOWER(g.address.addressText) LIKE LOWER(CONCAT('%', CAST(:q AS string), '%')))"
    )
    org.springframework.data.domain.Page<Long> findGymIdsWithFiltersV2(
            @org.springframework.data.repository.query.Param("q") String q,
            @org.springframework.data.repository.query.Param("categoryId") Long categoryId,
            @org.springframework.data.repository.query.Param("hasSubscriptionFilter") boolean hasSubscriptionFilter,
            @org.springframework.data.repository.query.Param("subscriptionIds") List<Long> subscriptionIds,
            org.springframework.data.domain.Pageable pageable);

    @org.springframework.data.jpa.repository.Query(
            value = "SELECT g.id FROM gyms g " +
                    "LEFT JOIN gym_subscriptions gs ON g.id = gs.gym_id " +
                    "LEFT JOIN gym_main_categories gmc ON g.id = gmc.gym_id " +
                    "LEFT JOIN gym_sub_categories gsc ON g.id = gsc.gym_id " +
                    "WHERE g.status = 'ACTIVE' " +
                    "AND (:hasSubscriptionFilter = false OR gs.package_id IN :subscriptionIds) " +
                    "AND (:categoryId IS NULL OR gmc.category_id = :categoryId OR gsc.category_id = :categoryId) " +
                    "AND (:q IS NULL OR LOWER(g.name) LIKE LOWER(CONCAT('%', CAST(:q AS text), '%')) OR LOWER(g.description) LIKE LOWER(CONCAT('%', CAST(:q AS text), '%')) OR LOWER(g.address_text) LIKE LOWER(CONCAT('%', CAST(:q AS text), '%'))) " +
                    "GROUP BY g.id, g.latitude, g.longitude " +
                    "ORDER BY (6371 * acos(least(1, cos(radians(:userLat)) * cos(radians(g.latitude)) * cos(radians(g.longitude) - radians(:userLng)) + sin(radians(:userLat)) * sin(radians(g.latitude))))) ASC",
            countQuery = "SELECT count(DISTINCT g.id) FROM gyms g " +
                    "LEFT JOIN gym_subscriptions gs ON g.id = gs.gym_id " +
                    "LEFT JOIN gym_main_categories gmc ON g.id = gmc.gym_id " +
                    "LEFT JOIN gym_sub_categories gsc ON g.id = gsc.gym_id " +
                    "WHERE g.status = 'ACTIVE' " +
                    "AND (:hasSubscriptionFilter = false OR gs.package_id IN :subscriptionIds) " +
                    "AND (:categoryId IS NULL OR gmc.category_id = :categoryId OR gsc.category_id = :categoryId) " +
                    "AND (:q IS NULL OR LOWER(g.name) LIKE LOWER(CONCAT('%', CAST(:q AS text), '%')) OR LOWER(g.description) LIKE LOWER(CONCAT('%', CAST(:q AS text), '%')) OR LOWER(g.address_text) LIKE LOWER(CONCAT('%', CAST(:q AS text), '%')))",
            nativeQuery = true
    )
    org.springframework.data.domain.Page<Long> findAllClosestWithFiltersNativeIdsV2(
            @org.springframework.data.repository.query.Param("q") String q,
            @org.springframework.data.repository.query.Param("categoryId") Long categoryId,
            @org.springframework.data.repository.query.Param("hasSubscriptionFilter") boolean hasSubscriptionFilter,
            @org.springframework.data.repository.query.Param("subscriptionIds") List<Long> subscriptionIds,
            @org.springframework.data.repository.query.Param("userLat") Double userLat,
            @org.springframework.data.repository.query.Param("userLng") Double userLng,
            org.springframework.data.domain.Pageable pageable);

    @Query(value = """
            SELECT CASE WHEN EXISTS (
                SELECT 1 FROM gyms g
                WHERE g.status = 'ACTIVE'
                  AND g.cover_image_url IS NOT NULL
                  AND (
                      g.cover_image_url = :fileId
                      OR RIGHT(g.cover_image_url, LENGTH(:fileId) + 1) = CONCAT('/', :fileId)
                  )
                UNION ALL
                SELECT 1 FROM gym_images gi
                JOIN gyms g ON g.id = gi.gym_id
                WHERE g.status = 'ACTIVE'
                  AND gi.url IS NOT NULL
                  AND (
                      gi.url = :fileId
                      OR RIGHT(gi.url, LENGTH(:fileId) + 1) = CONCAT('/', :fileId)
                  )
                UNION ALL
                SELECT 1 FROM room_images ri
                JOIN gym_rooms r ON r.id = ri.room_id
                JOIN gyms g ON g.id = r.gym_id
                WHERE g.status = 'ACTIVE'
                  AND ri.picture_url IS NOT NULL
                  AND (
                      ri.picture_url = :fileId
                      OR RIGHT(ri.picture_url, LENGTH(:fileId) + 1) = CONCAT('/', :fileId)
                  )
            ) THEN TRUE ELSE FALSE END
            """, nativeQuery = true)
    boolean existsActivePublicCoverFile(@org.springframework.data.repository.query.Param("fileId") String fileId);

    @Query("SELECT DISTINCT g.address.city FROM Gym g WHERE g.status = :status AND g.address.city IS NOT NULL AND TRIM(g.address.city) <> '' ORDER BY g.address.city")
    java.util.List<String> findDistinctCitiesByStatus(@org.springframework.data.repository.query.Param("status") GymStatus status);

    @Query("""
            SELECT DISTINCT c FROM Gym g
            JOIN g.mainCategories c
            WHERE g.status = :status AND c.name IS NOT NULL AND TRIM(c.name) <> ''
            """)
    java.util.List<Category> findDistinctMainCategoriesByStatus(@org.springframework.data.repository.query.Param("status") GymStatus status);

    @Query("""
            SELECT DISTINCT c FROM Gym g
            JOIN g.subCategories c
            WHERE g.status = :status AND c.name IS NOT NULL AND TRIM(c.name) <> ''
            """)
    java.util.List<Category> findDistinctSubCategoriesByStatus(@org.springframework.data.repository.query.Param("status") GymStatus status);

    @Query("""
            SELECT c, COUNT(DISTINCT g.id) FROM Gym g
            JOIN g.mainCategories c
            WHERE g.status = :status AND c.name IS NOT NULL AND TRIM(c.name) <> ''
            GROUP BY c
            """)
    java.util.List<Object[]> countGymsByMainCategory(@org.springframework.data.repository.query.Param("status") GymStatus status);

    @Query("""
            SELECT c, COUNT(DISTINCT g.id) FROM Gym g
            JOIN g.subCategories c
            WHERE g.status = :status AND c.name IS NOT NULL AND TRIM(c.name) <> ''
            GROUP BY c
            """)
    java.util.List<Object[]> countGymsBySubCategory(@org.springframework.data.repository.query.Param("status") GymStatus status);

    @org.springframework.data.jpa.repository.EntityGraph(attributePaths = {"mainCategories", "subCategories"})
    @Query("SELECT g FROM Gym g WHERE g.status = :status AND g.id IN :ids")
    List<Gym> findActiveWithCategoriesByIdIn(
            @org.springframework.data.repository.query.Param("ids") Collection<Long> ids,
            @org.springframework.data.repository.query.Param("status") GymStatus status);

    // Lightweight query for the live home-gym count on the search page. Only the
    // subscriptions are needed to derive the public minTier read-only value.
    @org.springframework.data.jpa.repository.EntityGraph(attributePaths = {"subscriptions"})
    @Query("SELECT g FROM Gym g WHERE g.status = :status")
    List<Gym> findActiveWithSubscriptions(
            @org.springframework.data.repository.query.Param("status") GymStatus status);

    // Home-gym listing (R1): only active gyms whose master switch is on and that
    // support at least one package from the subscriber's hierarchy.
    // categoryId is optional and matches either a main or a sub category, so the
    // mobile filter chips can use both levels without changing the paging total.
    @Query(
            value = "SELECT g.id FROM Gym g " +
                    "WHERE g.status = az.fitnest.catalog.model.enums.GymStatus.ACTIVE " +
                    "AND g.homeEligible = true " +
                    "AND EXISTS (SELECT s FROM g.subscriptions s WHERE s.packageId IN :packageIds) " +
                    "AND (:categoryId IS NULL " +
                    "OR EXISTS (SELECT mc FROM g.mainCategories mc WHERE mc.id = :categoryId) " +
                    "OR EXISTS (SELECT sc FROM g.subCategories sc WHERE sc.id = :categoryId)) " +
                    "AND (:q IS NULL OR LOWER(g.name) LIKE LOWER(CONCAT('%', CAST(:q AS string), '%')) " +
                    "OR LOWER(g.address.addressText) LIKE LOWER(CONCAT('%', CAST(:q AS string), '%'))) " +
                    // Stable ordering keeps pagination deterministic.
                    "ORDER BY LOWER(g.name), g.id"
    )
    org.springframework.data.domain.Page<Long> findHomeGymIds(
            @org.springframework.data.repository.query.Param("q") String q,
            @org.springframework.data.repository.query.Param("categoryId") Long categoryId,
            @org.springframework.data.repository.query.Param("packageIds") List<Long> packageIds,
            org.springframework.data.domain.Pageable pageable);

    @Query(
            value = "SELECT g.id FROM gyms g " +
                    "WHERE g.status = 'ACTIVE' AND g.home_eligible = true " +
                    "AND EXISTS (SELECT 1 FROM gym_subscriptions gs WHERE gs.gym_id = g.id AND gs.package_id IN :packageIds) " +
                    "AND (:categoryId IS NULL " +
                    "OR EXISTS (SELECT 1 FROM gym_main_categories gmc WHERE gmc.gym_id = g.id AND gmc.category_id = :categoryId) " +
                    "OR EXISTS (SELECT 1 FROM gym_sub_categories gsc WHERE gsc.gym_id = g.id AND gsc.category_id = :categoryId)) " +
                    "AND (:q IS NULL OR LOWER(g.name) LIKE LOWER(CONCAT('%', CAST(:q AS text), '%')) " +
                    "OR LOWER(g.address_text) LIKE LOWER(CONCAT('%', CAST(:q AS text), '%'))) " +
                    "GROUP BY g.id, g.latitude, g.longitude " +
                    "ORDER BY (6371 * acos(least(1, cos(radians(:userLat)) * cos(radians(g.latitude)) * cos(radians(g.longitude) - radians(:userLng)) + sin(radians(:userLat)) * sin(radians(g.latitude))))) ASC, g.id ASC",
            countQuery = "SELECT count(DISTINCT g.id) FROM gyms g " +
                    "WHERE g.status = 'ACTIVE' AND g.home_eligible = true " +
                    "AND EXISTS (SELECT 1 FROM gym_subscriptions gs WHERE gs.gym_id = g.id AND gs.package_id IN :packageIds) " +
                    "AND (:categoryId IS NULL " +
                    "OR EXISTS (SELECT 1 FROM gym_main_categories gmc WHERE gmc.gym_id = g.id AND gmc.category_id = :categoryId) " +
                    "OR EXISTS (SELECT 1 FROM gym_sub_categories gsc WHERE gsc.gym_id = g.id AND gsc.category_id = :categoryId)) " +
                    "AND (:q IS NULL OR LOWER(g.name) LIKE LOWER(CONCAT('%', CAST(:q AS text), '%')) " +
                    "OR LOWER(g.address_text) LIKE LOWER(CONCAT('%', CAST(:q AS text), '%')))",
            nativeQuery = true
    )
    org.springframework.data.domain.Page<Long> findClosestHomeGymIds(
            @org.springframework.data.repository.query.Param("q") String q,
            @org.springframework.data.repository.query.Param("categoryId") Long categoryId,
            @org.springframework.data.repository.query.Param("packageIds") List<Long> packageIds,
            @org.springframework.data.repository.query.Param("userLat") Double userLat,
            @org.springframework.data.repository.query.Param("userLng") Double userLng,
            org.springframework.data.domain.Pageable pageable);

    /**
     * One row can win. A second activation, including turning the gym back on, updates nothing.
     * The context is cleared so the managed gym does not flush a null timestamp back over the claim.
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update Gym g set g.newGymPushSentAt = :sentAt where g.id = :id and g.newGymPushSentAt is null")
    int claimNewGymPush(@Param("id") Long id, @Param("sentAt") LocalDateTime sentAt);

    @Modifying
    @Query("update Gym g set g.newGymPushSentAt = null where g.id = :id and g.newGymPushSentAt = :sentAt")
    int releaseNewGymPush(@Param("id") Long id, @Param("sentAt") LocalDateTime sentAt);

    /** Dashboard: names only, without the list graph. */
    @org.springframework.data.jpa.repository.Query("SELECT g.id, g.name FROM Gym g WHERE g.id IN :ids")
    List<Object[]> findNamesByIdIn(@org.springframework.data.repository.query.Param("ids") java.util.Collection<Long> ids);
}
