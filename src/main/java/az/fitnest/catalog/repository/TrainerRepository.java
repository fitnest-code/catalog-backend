package az.fitnest.catalog.repository;

import az.fitnest.catalog.model.entity.Trainer;
import az.fitnest.catalog.util.SearchText;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

public interface TrainerRepository
        extends JpaRepository<Trainer, Long> {
    @Query(value = "SELECT t FROM Trainer t WHERE t.gymId = :gymId")
    public Page<Trainer> findByGymId(@Param(value = "gymId") Long gymId, Pageable pageable);

    @Query("SELECT t FROM Trainer t LEFT JOIN FETCH t.profession WHERE t.gymId = :gymId ORDER BY t.id ASC")
    java.util.List<Trainer> findPreviewByGymId(@Param("gymId") Long gymId, Pageable pageable);

    @Modifying
    @Transactional
    @Query("UPDATE Trainer t SET t.profession = NULL")
    void clearAllProfessions();

    boolean existsByEmail(String email);
    boolean existsByPhone(String phone);

    String SEARCH_WHERE = "FROM trainers t WHERE t.gym_id = :gymId AND ("
            + "translate(lower(coalesce(t.first_name,'') || ' ' || coalesce(t.last_name,'')), '" + SearchText.SQL_FROM + "', '" + SearchText.SQL_TO + "') LIKE :pat ESCAPE '\\' "
            + "OR translate(lower(t.email), '" + SearchText.SQL_FROM + "', '" + SearchText.SQL_TO + "') LIKE :pat ESCAPE '\\' "
            + "OR regexp_replace(coalesce(t.phone,''), '\\D', '', 'g') LIKE :phonePat "
            + "OR CAST(t.id AS text) = :idText)";

    /** Search within one gym. :pat folded LIKE pattern; :phonePat digits LIKE ('!' = off); :idText exact id ('-' = off). */
    @Query(value = "SELECT t.* " + SEARCH_WHERE + " ORDER BY t.id ASC", countQuery = "SELECT count(*) " + SEARCH_WHERE, nativeQuery = true)
    Page<Trainer> searchAsc(@Param("gymId") Long gymId, @Param("pat") String pat, @Param("phonePat") String phonePat, @Param("idText") String idText, Pageable pageable);

    @Query(value = "SELECT t.* " + SEARCH_WHERE + " ORDER BY t.id DESC", countQuery = "SELECT count(*) " + SEARCH_WHERE, nativeQuery = true)
    Page<Trainer> searchDesc(@Param("gymId") Long gymId, @Param("pat") String pat, @Param("phonePat") String phonePat, @Param("idText") String idText, Pageable pageable);
}
