package az.fitnest.catalog.repository;

import az.fitnest.catalog.model.entity.SupportedService;
import az.fitnest.catalog.util.SearchText;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface SupportedServiceRepository extends JpaRepository<SupportedService, Long> {
    java.util.List<SupportedService> findAllByGymId(Long gymId);
    java.util.List<SupportedService> findAllByGymIdIsNull();
    void deleteAllByGymId(Long gymId);
    @org.springframework.data.jpa.repository.Query("SELECT s FROM SupportedService s WHERE LOWER(s.name) = LOWER(:name) AND (:gymId IS NULL AND s.gymId IS NULL OR s.gymId = :gymId)")
    java.util.Optional<SupportedService> findByNameIgnoreCaseAndGymId(@org.springframework.data.repository.query.Param("name") String name, @org.springframework.data.repository.query.Param("gymId") Long gymId);

    @org.springframework.data.jpa.repository.Modifying
    @org.springframework.data.jpa.repository.Query(value = "DELETE FROM gym_subscription_services WHERE supported_service_id = :serviceId", nativeQuery = true)
    void deleteSubscriptionAssociations(@org.springframework.data.repository.query.Param("serviceId") Long serviceId);

    @org.springframework.data.jpa.repository.Modifying
    @org.springframework.data.jpa.repository.Query(value = "DELETE FROM gym_subscription_services WHERE gym_subscription_id IN (SELECT id FROM gym_subscriptions WHERE gym_id = :gymId)", nativeQuery = true)
    void deleteSubscriptionAssociationsByGymId(@org.springframework.data.repository.query.Param("gymId") Long gymId);

    String FOLD_NAME = "translate(lower(name), '" + SearchText.SQL_FROM + "', '" + SearchText.SQL_TO + "')";
    String FOLD_TRIM_NAME = "translate(lower(trim(name)), '" + SearchText.SQL_FROM + "', '" + SearchText.SQL_TO + "')";

    /** Shared services, page + count. :pat is a folded LIKE pattern ('%' = all), see SearchText. */
    @org.springframework.data.jpa.repository.Query(
            value = "SELECT * FROM supported_services WHERE gym_id IS NULL AND " + FOLD_NAME + " LIKE :pat ESCAPE '\\' ORDER BY lower(name), id",
            countQuery = "SELECT count(*) FROM supported_services WHERE gym_id IS NULL AND " + FOLD_NAME + " LIKE :pat ESCAPE '\\'",
            nativeQuery = true)
    org.springframework.data.domain.Page<SupportedService> searchShared(@org.springframework.data.repository.query.Param("pat") String pat, org.springframework.data.domain.Pageable pageable);

    /** Shared services whose folded trimmed name is in :names (already folded in Java). */
    @org.springframework.data.jpa.repository.Query(
            value = "SELECT * FROM supported_services WHERE gym_id IS NULL AND " + FOLD_TRIM_NAME + " IN (:names) ORDER BY lower(name), id",
            nativeQuery = true)
    java.util.List<SupportedService> findSharedByFoldedNames(@org.springframework.data.repository.query.Param("names") java.util.Collection<String> names);
}
