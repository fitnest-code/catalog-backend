package az.fitnest.catalog.service.admin;

import az.fitnest.catalog.dto.PaginatedResponse;
import az.fitnest.catalog.dto.response.admin.AdminGymExportRow;
import az.fitnest.catalog.dto.response.admin.AdminGymRow;
import az.fitnest.catalog.util.AzerbaijanLocations;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Admin panel gyms table: one SQL round trip (rows + total via a window count, owner via a LATERAL join).
 * Drafts are never listed. Search ignores case and Azerbaijani letters, so "resad" finds "Rəşad".
 */
@Service
@RequiredArgsConstructor
public class AdminGymListService {

    /** lower() + Azerbaijani letters folded to Latin (ı/İ→i, ə→e, ş→s, ç→c, ğ→g, ö→o, ü→u); U+0307 from lower('İ') is dropped. */
    private static final String FROM = "ıİəşçğöü̇";
    private static final String TO = "iiescgou";
    private static final String FOLD = "translate(lower(%s), '" + FROM + "', '" + TO + "')";

    private static final Map<String, String> ORDER = Map.of(
            "name_asc", fold("g.name") + " ASC",
            "name_desc", fold("g.name") + " DESC",
            "owner_asc", fold("o.owner_name") + " ASC NULLS LAST",
            "owner_desc", fold("o.owner_name") + " DESC NULLS LAST",
            "oldest", "g.created_date ASC NULLS LAST",
            "newest", "g.created_date DESC NULLS LAST");

    /** Gyms plus their owner: the first Super admin / Admin by id (as the old list showed). */
    private static final String FROM_GYMS = """
            FROM gyms g
            LEFT JOIN LATERAL (
                SELECT NULLIF(TRIM(CONCAT_WS(' ', a.name, a.surname)), '') AS owner_name
                FROM gym_admins a
                WHERE a.gym_id = g.id AND LOWER(a.role) IN ('super admin', 'admin')
                ORDER BY a.id
                LIMIT 1
            ) o ON TRUE
            WHERE %s
            """;

    private static final List<String> STATUSES = List.of("ACTIVE", "INACTIVE");

    private static final int EXPORT_LIMIT = 5000;

    private final EntityManager entityManager;

    /**
     * @param onlyAdminUserId when set (gym staff, not a platform admin), only gyms this user administers
     * @param status ACTIVE or INACTIVE; anything else means both
     * @param sort a key of {@link #ORDER}; anything else means newest first
     */
    @Transactional(readOnly = true)
    public PaginatedResponse<AdminGymRow> list(int page, int size, String search, String status, String sort,
                                               Long onlyAdminUserId) {
        Filter filter = filter(search, status, onlyAdminUserId);
        List<String> where = filter.where();
        Map<String, Object> params = filter.params();

        String sql = """
                SELECT g.id, g.name, g.city, g.rayon, g.address_text, g.status, o.owner_name, COUNT(*) OVER () AS total
                %s
                ORDER BY %s, g.id DESC
                LIMIT :limit OFFSET :offset
                """.formatted(from(where), orderBy(sort));

        Query query = entityManager.createNativeQuery(sql);
        params.forEach(query::setParameter);
        query.setParameter("limit", size);
        query.setParameter("offset", (long) page * size);

        @SuppressWarnings("unchecked")
        List<Object[]> rows = query.getResultList();
        long total = rows.isEmpty() ? (page == 0 ? 0 : countPastEnd(where, params)) : ((Number) rows.get(0)[7]).longValue();
        List<AdminGymRow> items = rows.stream().map(AdminGymListService::toRow).toList();
        return PaginatedResponse.<AdminGymRow>builder().items(items).total(total).page(page).pageSize(size).build();
    }

    /** A page past the end has no row to carry the window count; only then is a separate COUNT run. */
    private long countPastEnd(List<String> where, Map<String, Object> params) {
        Query count = entityManager.createNativeQuery("SELECT COUNT(*) " + from(where));
        params.forEach(count::setParameter);
        return ((Number) count.getSingleResult()).longValue();
    }

    private static AdminGymRow toRow(Object[] r) {
        return new AdminGymRow(((Number) r[0]).longValue(), (String) r[1], fullAddress(r), (String) r[6], (String) r[5]);
    }

    private static String fullAddress(Object[] r) {
        String address = Stream.of(r[2], r[3], r[4])
                .filter(Objects::nonNull)
                .map(value -> AzerbaijanLocations.repairMojibake(value.toString()).strip())
                .filter(value -> !value.isEmpty())
                .collect(Collectors.joining(", "));
        return address.isEmpty() ? null : address;
    }

    /** WHERE clauses plus their named parameters; shared by the table and the export. */
    record Filter(List<String> where, Map<String, Object> params) {
    }

    static Filter filter(String search, String status, Long onlyAdminUserId) {
        List<String> where = new ArrayList<>(List.of("g.status <> 'DRAFT'"));
        Map<String, Object> params = new HashMap<>();
        if (status != null && STATUSES.contains(status.toUpperCase(Locale.ROOT))) {
            where.add("g.status = :status");
            params.put("status", status.toUpperCase(Locale.ROOT));
        }
        if (onlyAdminUserId != null) {
            where.add("g.id IN (SELECT ga.gym_id FROM gym_admins ga WHERE ga.user_id = :uid)");
            params.put("uid", onlyAdminUserId);
        }
        String term = search == null ? "" : search.strip();
        if (!term.isEmpty()) {
            where.add(Stream.of("g.name", "g.city", "g.rayon", "g.address_text", "o.owner_name")
                    .map(column -> fold(column) + " LIKE :q ESCAPE '\\'")
                    .collect(Collectors.joining(" OR ", "(", ")")));
            params.put("q", "%" + likeEscape(foldJava(term)) + "%");
        }
        return new Filter(where, params);
    }

    static String orderBy(String sort) {
        return ORDER.getOrDefault(sort, ORDER.get("newest"));
    }

    /**
     * Same filter and order as {@link #list}, capped at {@link #EXPORT_LIMIT} rows, with phone, email and category
     * names; categories come from one extra query for all returned gyms.
     */
    @Transactional(readOnly = true)
    public List<AdminGymExportRow> export(String search, String status, String sort, Long onlyAdminUserId) {
        Filter filter = filter(search, status, onlyAdminUserId);
        Query query = entityManager.createNativeQuery("""
                SELECT g.id, g.name, g.city, g.rayon, g.address_text, g.status, o.owner_name, g.phone, g.email
                %s
                ORDER BY %s, g.id DESC
                LIMIT :limit
                """.formatted(from(filter.where()), orderBy(sort)));
        filter.params().forEach(query::setParameter);
        query.setParameter("limit", EXPORT_LIMIT);
        @SuppressWarnings("unchecked")
        List<Object[]> rows = query.getResultList();
        if (rows.isEmpty()) return List.of();

        Map<Long, List<String>> main = new HashMap<>();
        Map<Long, List<String>> sub = new HashMap<>();
        Query categories = entityManager.createNativeQuery("""
                SELECT l.gym_id, c.name, l.main FROM (
                    SELECT gym_id, category_id, TRUE AS main FROM gym_main_categories WHERE gym_id IN (:ids)
                    UNION ALL
                    SELECT gym_id, category_id, FALSE FROM gym_sub_categories WHERE gym_id IN (:ids)
                ) l JOIN categories c ON c.id = l.category_id
                ORDER BY c.name
                """);
        categories.setParameter("ids", rows.stream().map(r -> ((Number) r[0]).longValue()).toList());
        @SuppressWarnings("unchecked")
        List<Object[]> links = categories.getResultList();
        for (Object[] l : links) {
            (Boolean.TRUE.equals(l[2]) ? main : sub).computeIfAbsent(((Number) l[0]).longValue(), k -> new ArrayList<>())
                    .add((String) l[1]);
        }
        return rows.stream().map(r -> {
            long id = ((Number) r[0]).longValue();
            return new AdminGymExportRow(id, (String) r[1], fullAddress(r), (String) r[6], (String) r[5],
                    (String) r[7], (String) r[8], main.getOrDefault(id, List.of()), sub.getOrDefault(id, List.of()));
        }).toList();
    }

    private static String from(List<String> where) {
        return FROM_GYMS.formatted(String.join(" AND ", where));
    }

    private static String fold(String column) {
        return FOLD.formatted(column);
    }

    /** Same folding as {@link #FOLD}, for the search term. */
    static String foldJava(String text) {
        StringBuilder out = new StringBuilder();
        for (char c : text.toLowerCase(Locale.ROOT).toCharArray()) {
            int i = FROM.indexOf(c);
            if (i < 0) out.append(c);
            else if (i < TO.length()) out.append(TO.charAt(i));
        }
        return out.toString();
    }

    static String likeEscape(String text) {
        return text.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }
}
