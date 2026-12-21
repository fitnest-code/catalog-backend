package az.fitnest.catalog.repository;

import az.fitnest.catalog.model.entity.Trainer;
import az.fitnest.catalog.util.SearchText;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

public interface TrainerRepository
        extends JpaRepository<Trainer, Long> {
    // Profession is fetched with the trainers: gym detail maps them on an async thread with no session,
    // where a lazy Profession proxy throws LazyInitializationException (and per-trainer loads would be N+1).
    @EntityGraph(attributePaths = "profession")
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
            + "OR CAST(t.id AS text) = :idText "
            + "OR EXISTS (SELECT 1 FROM trainer_enabled_lessons l JOIN lesson_types lt ON lt.id = l.lesson_type_id WHERE l.trainer_id = t.id AND "
            + "translate(lower(lt.name), '" + SearchText.SQL_FROM + "', '" + SearchText.SQL_TO + "') LIKE :pat ESCAPE '\\') "
            + "OR EXISTS (SELECT 1 FROM trainer_enabled_lessons l JOIN category_lesson_types cl ON cl.lesson_type_id = l.lesson_type_id "
            + "JOIN categories c ON c.id = cl.category_id WHERE l.trainer_id = t.id AND "
            + "translate(lower(c.name), '" + SearchText.SQL_FROM + "', '" + SearchText.SQL_TO + "') LIKE :pat ESCAPE '\\'))";

    /** Search within one gym. :pat folded LIKE pattern; :phonePat digits LIKE ('!' = off); :idText exact id ('-' = off). */
    @Query(value = "SELECT t.* " + SEARCH_WHERE + " ORDER BY t.id ASC", countQuery = "SELECT count(*) " + SEARCH_WHERE, nativeQuery = true)
    Page<Trainer> searchAsc(@Param("gymId") Long gymId, @Param("pat") String pat, @Param("phonePat") String phonePat, @Param("idText") String idText, Pageable pageable);

    @Query(value = "SELECT t.* " + SEARCH_WHERE + " ORDER BY t.id DESC", countQuery = "SELECT count(*) " + SEARCH_WHERE, nativeQuery = true)
    Page<Trainer> searchDesc(@Param("gymId") Long gymId, @Param("pat") String pat, @Param("phonePat") String phonePat, @Param("idText") String idText, Pageable pageable);

    /** (trainer_id, lesson_type_id, category_id or null) for all trainers of a page in one query. */
    @Query(value = "SELECT l.trainer_id, l.lesson_type_id, cl.category_id FROM trainer_enabled_lessons l "
            + "LEFT JOIN category_lesson_types cl ON cl.lesson_type_id = l.lesson_type_id WHERE l.trainer_id IN (:ids)", nativeQuery = true)
    java.util.List<Object[]> findLessonAndCategoryLinks(@Param("ids") java.util.Collection<Long> ids);
}
