package az.fitnest.catalog.service.admin;

import az.fitnest.catalog.client.CachedUser;
import az.fitnest.catalog.client.UserSearchClient;
import az.fitnest.catalog.client.UserServiceGrpcClient;
import az.fitnest.catalog.dto.PaginatedResponse;
import az.fitnest.catalog.dto.response.admin.GymEntryRow;
import az.fitnest.catalog.dto.response.admin.GymEntrySummary;
import az.fitnest.catalog.exception.BadRequestException;
import az.fitnest.catalog.exception.ResourceNotFoundException;
import az.fitnest.catalog.model.entity.Gym;
import az.fitnest.catalog.repository.GymRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/** Admin panel gym entries: SQL-paged table, export and totals/trends (no per-row loading, one batch user lookup). */
@Service
@RequiredArgsConstructor
public class AdminGymEntryService {

    static final ZoneId BAKU = ZoneId.of("Asia/Baku");
    static final int EXPORT_LIMIT = 5000;
    static final int SEARCH_LIMIT = 500;
    private static final int MAX_TREND_DAYS = 92;
    private static final int DEFAULT_TREND_DAYS = 30;

    /** Same rule as the old analytics: ELIGIBLE or "Uğurlu", case-insensitive; null/anything else is a failure. */
    static final String SUCCESS = "COALESCE(lower(h.status) IN ('eligible', 'uğurlu'), FALSE)";

    private static final Map<String, String> ORDER = Map.of(
            "date_desc", "h.scan_date DESC",
            "date_asc", "h.scan_date ASC",
            "amount_desc", "COALESCE(h.amount, 0) DESC, h.scan_date DESC",
            "amount_asc", "COALESCE(h.amount, 0) ASC, h.scan_date DESC");

    private static final String FROM = """
            FROM gym_entrance_history h
            LEFT JOIN categories c ON c.id = h.category_id
            WHERE %s
            """;

    private final EntityManager entityManager;
    private final GymRepository gymRepository;
    private final AdminGymAccess access;
    private final UserServiceGrpcClient userServiceGrpcClient;
    private final UserSearchClient userSearchClient;

    record Filter(List<String> where, Map<String, Object> params) {
    }

    // ---- pure builders (unit tested) ----

    static Filter filter(long gymId, String status, LocalDate from, LocalDate to, Long userIdMatch, List<Long> userIds) {
        List<String> where = new ArrayList<>(List.of("h.gym_id = :gymId"));
        Map<String, Object> params = new HashMap<>();
        params.put("gymId", gymId);
        if ("SUCCESSFUL".equals(status)) where.add(SUCCESS);
        else if ("UNSUCCESSFUL".equals(status)) where.add("NOT " + SUCCESS);
        if (from != null && to != null) {
            where.add("h.scan_date >= :start AND h.scan_date < :end");
            params.put("start", from.atStartOfDay());
            params.put("end", to.plusDays(1).atStartOfDay());
        }
        if (userIdMatch != null || userIds != null) {
            List<String> or = new ArrayList<>();
            if (userIdMatch != null) {
                or.add("h.user_id = :userIdMatch");
                params.put("userIdMatch", userIdMatch);
            }
            if (userIds != null && !userIds.isEmpty()) {
                or.add("h.user_id IN (:userIds)");
                params.put("userIds", userIds);
            }
            where.add(or.isEmpty() ? "FALSE" : "(" + String.join(" OR ", or) + ")");
        }
        return new Filter(where, params);
    }

    /** The user id to match directly when the term is all digits and fits a Long (max 19 chars), else null. */
    static Long digitsUserId(String term) {
        if (term == null || term.isEmpty() || term.length() > 19 || !term.chars().allMatch(ch -> ch >= '0' && ch <= '9')) {
            return null;
        }
        try {
            return Long.parseLong(term);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    static String orderBy(String sort) {
        return sort == null ? ORDER.get("date_desc") : ORDER.getOrDefault(sort, ORDER.get("date_desc"));
    }

    /** Trend window: the given range when 2..92 days long, else the last 30 days ending today. {from, to} */
    static LocalDate[] trendWindow(LocalDate from, LocalDate to, LocalDate today) {
        if (from != null && to != null) {
            long days = ChronoUnit.DAYS.between(from, to) + 1;
            if (days >= 2 && days <= MAX_TREND_DAYS) return new LocalDate[]{from, to};
        }
        return new LocalDate[]{today.minusDays(DEFAULT_TREND_DAYS - 1), today};
    }

    /** Overrides replace totals only when no date range is given. */
    static boolean useOverrides(LocalDate from, LocalDate to) {
        return from == null && to == null;
    }

    public static String normalizeStatus(String status) {
        if (status == null || status.isBlank()) return null;
        String s = status.strip().toUpperCase(Locale.ROOT);
        if (!s.equals("SUCCESSFUL") && !s.equals("UNSUCCESSFUL")) throw new BadRequestException("Invalid status");
        return s;
    }

    // ---- service ----

    @Transactional(readOnly = true)
    public GymEntrySummary summary(long gymId, LocalDate from, LocalDate to) {
        Gym gym = gymFor(gymId);
        Filter f = filter(gymId, null, from, to, null, null);
        Query q = entityManager.createNativeQuery("""
                SELECT COUNT(*) FILTER (WHERE %1$s), COUNT(*) FILTER (WHERE NOT %1$s),
                       COALESCE(SUM(h.amount) FILTER (WHERE %1$s), 0)
                %2$s
                """.formatted(SUCCESS, FROM.formatted(String.join(" AND ", f.where()))));
        f.params().forEach(q::setParameter);
        Object[] r = (Object[]) q.getSingleResult();
        long successful = ((Number) r[0]).longValue();
        long failed = ((Number) r[1]).longValue();
        double profit = ((Number) r[2]).doubleValue();

        boolean overridden = false;
        if (useOverrides(from, to)) {
            if (gym.getAnalyticsProfitOverride() != null) { profit = gym.getAnalyticsProfitOverride(); overridden = true; }
            if (gym.getAnalyticsSuccessfulScansOverride() != null) { successful = gym.getAnalyticsSuccessfulScansOverride(); overridden = true; }
            if (gym.getAnalyticsFailedScansOverride() != null) { failed = gym.getAnalyticsFailedScansOverride(); overridden = true; }
        }

        LocalDate[] w = trendWindow(from, to, LocalDate.now(BAKU));
        Filter tf = filter(gymId, null, w[0], w[1], null, null);
        Query tq = entityManager.createNativeQuery("""
                SELECT CAST(h.scan_date AS date) AS d, COUNT(*) FILTER (WHERE %1$s), COUNT(*) FILTER (WHERE NOT %1$s),
                       COALESCE(SUM(h.amount) FILTER (WHERE %1$s), 0)
                %2$s
                GROUP BY CAST(h.scan_date AS date)
                """.formatted(SUCCESS, FROM.formatted(String.join(" AND ", tf.where()))));
        tf.params().forEach(tq::setParameter);
        @SuppressWarnings("unchecked")
        List<Object[]> days = tq.getResultList();
        Map<LocalDate, Object[]> byDay = new HashMap<>();
        for (Object[] d : days) byDay.put(toDate(d[0]), d);
        List<Double> tp = new ArrayList<>(), ts = new ArrayList<>(), tfail = new ArrayList<>();
        for (LocalDate d = w[0]; !d.isAfter(w[1]); d = d.plusDays(1)) {
            Object[] row = byDay.get(d);
            ts.add(row == null ? 0.0 : ((Number) row[1]).doubleValue());
            tfail.add(row == null ? 0.0 : ((Number) row[2]).doubleValue());
            tp.add(row == null ? 0.0 : ((Number) row[3]).doubleValue());
        }
        return new GymEntrySummary(profit, successful, failed, overridden,
                new GymEntrySummary.Trends(tp, ts, tfail), w[0].toString(), w[1].toString());
    }

    @Transactional(readOnly = true)
    public PaginatedResponse<GymEntryRow> list(long gymId, int page, int size, String search, String status, String sort,
                                               LocalDate from, LocalDate to) {
        access.require(gymId);
        Filter f = searchFilter(gymId, search, status, from, to);
        if (f == null) {
            return PaginatedResponse.<GymEntryRow>builder().items(List.of()).total(0).page(page).pageSize(size).build();
        }
        Query q = rowsQuery(f, sort, " LIMIT :limit OFFSET :offset");
        q.setParameter("limit", size);
        q.setParameter("offset", (long) page * size);
        @SuppressWarnings("unchecked")
        List<Object[]> rows = q.getResultList();
        long total = rows.isEmpty() ? (page == 0 ? 0 : countPastEnd(f)) : ((Number) rows.get(0)[7]).longValue();
        return PaginatedResponse.<GymEntryRow>builder().items(toRows(rows)).total(total).page(page).pageSize(size).build();
    }

    public record Export(List<GymEntryRow> rows, boolean truncated) {
    }

    @Transactional(readOnly = true)
    public Export export(long gymId, String search, String status, String sort, LocalDate from, LocalDate to) {
        access.require(gymId);
        Filter f = searchFilter(gymId, search, status, from, to);
        if (f == null) return new Export(List.of(), false);
        Query q = rowsQuery(f, sort, " LIMIT :limit");
        q.setParameter("limit", EXPORT_LIMIT + 1); // one extra row tells us the export was cut
        @SuppressWarnings("unchecked")
        List<Object[]> rows = q.getResultList();
        boolean truncated = rows.size() > EXPORT_LIMIT;
        return new Export(toRows(truncated ? rows.subList(0, EXPORT_LIMIT) : rows), truncated);
    }

    /** null = the search matched nobody, so there is nothing to query. */
    private Filter searchFilter(long gymId, String search, String status, LocalDate from, LocalDate to) {
        String term = search == null ? "" : search.strip();
        Long userIdMatch = null;
        List<Long> ids = null;
        if (!term.isEmpty()) {
            userIdMatch = digitsUserId(term);
            ids = userSearchClient.searchUserIds(term, SEARCH_LIMIT);
            if (userIdMatch == null && ids.isEmpty()) return null;
        }
        return filter(gymId, status, from, to, userIdMatch, ids);
    }

    private Query rowsQuery(Filter f, String sort, String limitClause) {
        Query q = entityManager.createNativeQuery("""
                SELECT h.id, h.user_id, h.scan_date, CASE WHEN %s THEN 'SUCCESSFUL' ELSE 'UNSUCCESSFUL' END,
                       h.reason, COALESCE(h.amount, 0), c.name, COUNT(*) OVER ()
                %s
                ORDER BY %s, h.id DESC
                """.formatted(SUCCESS, FROM.formatted(String.join(" AND ", f.where())), orderBy(sort)) + limitClause);
        f.params().forEach(q::setParameter);
        return q;
    }

    private long countPastEnd(Filter f) {
        Query q = entityManager.createNativeQuery("SELECT COUNT(*) " + FROM.formatted(String.join(" AND ", f.where())));
        f.params().forEach(q::setParameter);
        return ((Number) q.getSingleResult()).longValue();
    }

    private List<GymEntryRow> toRows(List<Object[]> rows) {
        if (rows.isEmpty()) return List.of();
        Map<Long, CachedUser> users = userServiceGrpcClient.getUsersByIds(
                rows.stream().map(r -> ((Number) r[1]).longValue()).distinct().toList());
        return rows.stream().map(r -> {
            long userId = ((Number) r[1]).longValue();
            CachedUser u = users.get(userId);
            String name = u == null ? null : ((u.getFirstName() == null ? "" : u.getFirstName()) + " "
                    + (u.getLastName() == null ? "" : u.getLastName())).strip();
            if (name == null || name.isEmpty()) name = "İstifadəçi #" + userId;
            return new GymEntryRow(((Number) r[0]).longValue(), userId, name,
                    u == null ? null : blankToNull(u.getMobile()), u == null ? null : blankToNull(u.getProfileImageUrl()),
                    toDateTime(r[2]).toString(), (String) r[3], (String) r[4], ((Number) r[5]).doubleValue(), (String) r[6]);
        }).toList();
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s;
    }

    private static LocalDate toDate(Object o) {
        return o instanceof java.sql.Date d ? d.toLocalDate() : LocalDate.parse(Objects.toString(o));
    }

    private static LocalDateTime toDateTime(Object o) {
        if (o instanceof java.sql.Timestamp t) return t.toLocalDateTime();
        return (LocalDateTime) o;
    }

    private Gym gymFor(long gymId) {
        access.requireStaff(gymId);
        return gymRepository.findById(gymId)
                .orElseThrow(() -> new ResourceNotFoundException("GYM_NOT_FOUND", "error.gym_not_found"));
    }
}
