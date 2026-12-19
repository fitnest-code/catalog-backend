package az.fitnest.catalog.service.admin;

import az.fitnest.catalog.dto.PaginatedResponse;
import az.fitnest.catalog.dto.response.admin.AdminCategoryDetail;
import az.fitnest.catalog.dto.response.admin.AdminCategoryLessonType;
import az.fitnest.catalog.dto.response.admin.AdminCategoryRow;
import az.fitnest.catalog.exception.ResourceNotFoundException;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Admin panel categories: the cards in one SQL round trip (name in the asked language and the total in the same query),
 * the edit window in two (the category with its lesson types, then every name translation of them).
 */
@Service
@RequiredArgsConstructor
public class AdminCategoryService {

    public static final String BASE_LANGUAGE = "AZ";

    private static final String SHOWN_NAME = "COALESCE(NULLIF(t.field_value, ''), c.name)";

    private static final String FROM_CATEGORIES = """
            FROM categories c
            LEFT JOIN translations t ON t.entity_type = 'CATEGORY' AND t.entity_id = CAST(c.id AS varchar)
                AND t.field_name = 'name' AND t.language_code = :lang
            %s
            """;

    private final EntityManager entityManager;

    /** @param language upper case code, already checked by the caller */
    @Transactional(readOnly = true)
    public PaginatedResponse<AdminCategoryRow> list(int page, int size, String search, String language) {
        Map<String, Object> params = new HashMap<>();
        params.put("lang", language);
        String term = search == null ? "" : search.strip();
        String where = "";
        if (!term.isEmpty()) {
            where = "WHERE " + AdminSqlText.fold("c.name") + " LIKE :q ESCAPE '\\' OR "
                    + AdminSqlText.fold(SHOWN_NAME) + " LIKE :q ESCAPE '\\'";
            params.put("q", AdminSqlText.likePattern(term));
        }
        Query query = entityManager.createNativeQuery("SELECT c.id, " + SHOWN_NAME
                + " AS name, c.photo_url, c.icon_url, COUNT(*) OVER () AS total "
                + FROM_CATEGORIES.formatted(where)
                + "ORDER BY " + AdminSqlText.fold(SHOWN_NAME) + ", c.id LIMIT :limit OFFSET :offset");
        params.forEach(query::setParameter);
        query.setParameter("limit", size);
        query.setParameter("offset", (long) page * size);

        @SuppressWarnings("unchecked")
        List<Object[]> rows = query.getResultList();
        long total = rows.isEmpty() ? (page == 0 ? 0 : countPastEnd(where, params)) : ((Number) rows.get(0)[4]).longValue();
        List<AdminCategoryRow> items = rows.stream()
                .map(r -> new AdminCategoryRow(((Number) r[0]).longValue(), (String) r[1], (String) r[2], (String) r[3]))
                .toList();
        return PaginatedResponse.<AdminCategoryRow>builder().items(items).total(total).page(page).pageSize(size).build();
    }

    /** A page past the end has no row to carry the window count; only then is a separate COUNT run. */
    private long countPastEnd(String where, Map<String, Object> params) {
        Query count = entityManager.createNativeQuery("SELECT COUNT(*) " + FROM_CATEGORIES.formatted(where));
        params.forEach(count::setParameter);
        return ((Number) count.getSingleResult()).longValue();
    }

    @Transactional(readOnly = true)
    public AdminCategoryDetail detail(long id) {
        Query base = entityManager.createNativeQuery("""
                SELECT c.name, c.photo_url, c.icon_url, lt.id, lt.name
                FROM categories c
                LEFT JOIN category_lesson_types clt ON clt.category_id = c.id
                LEFT JOIN lesson_types lt ON lt.id = clt.lesson_type_id
                WHERE c.id = :id
                ORDER BY lt.id
                """);
        base.setParameter("id", id);
        @SuppressWarnings("unchecked")
        List<Object[]> rows = base.getResultList();
        if (rows.isEmpty()) {
            throw new ResourceNotFoundException("CATEGORY_NOT_FOUND", "error.category_not_found");
        }

        Map<String, String> names = new LinkedHashMap<>();
        names.put(BASE_LANGUAGE, (String) rows.get(0)[0]);
        Map<Long, Map<String, String>> lessonTypeNames = new LinkedHashMap<>();
        for (Object[] r : rows) {
            if (r[3] != null) {
                lessonTypeNames.computeIfAbsent(((Number) r[3]).longValue(), k -> new LinkedHashMap<>(Map.of(BASE_LANGUAGE, (String) r[4])));
            }
        }

        Query translations = entityManager.createNativeQuery("""
                SELECT entity_type, entity_id, language_code, field_value
                FROM translations
                WHERE field_name = 'name' AND field_value IS NOT NULL AND field_value <> ''
                  AND ((entity_type = 'CATEGORY' AND entity_id = :cid)
                       OR (entity_type = 'LessonType' AND entity_id IN (:ltids)))
                """);
        translations.setParameter("cid", Long.toString(id));
        // IN () is not valid SQL; an id that matches nothing keeps one query for every case.
        translations.setParameter("ltids", lessonTypeNames.isEmpty() ? List.of("-") : lessonTypeNames.keySet().stream().map(String::valueOf).toList());
        @SuppressWarnings("unchecked")
        List<Object[]> found = translations.getResultList();
        for (Object[] r : found) {
            String language = ((String) r[2]).toUpperCase(Locale.ROOT);
            if ("CATEGORY".equals(r[0])) {
                names.put(language, (String) r[3]);
            } else {
                Map<String, String> target = lessonTypeNames.get(Long.parseLong((String) r[1]));
                if (target != null) target.put(language, (String) r[3]);
            }
        }

        List<AdminCategoryLessonType> lessonTypes = new ArrayList<>(lessonTypeNames.size());
        lessonTypeNames.forEach((ltId, ltNames) -> lessonTypes.add(new AdminCategoryLessonType(ltId, ltNames)));
        return new AdminCategoryDetail(id, names, (String) rows.get(0)[1], (String) rows.get(0)[2], lessonTypes);
    }
}
