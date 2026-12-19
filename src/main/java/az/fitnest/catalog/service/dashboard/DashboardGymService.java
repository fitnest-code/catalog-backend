package az.fitnest.catalog.service.dashboard;

import az.fitnest.catalog.util.SqlValues;

import az.fitnest.catalog.dto.dashboard.DashboardGymEntryRecord;
import az.fitnest.catalog.dto.dashboard.DashboardGymObligationItem;
import az.fitnest.catalog.dto.dashboard.DashboardGymObligationsResponse;
import az.fitnest.catalog.dto.dashboard.DashboardQrSparklineResponse;
import az.fitnest.catalog.dto.dashboard.DashboardQrSparklineResponse.AppQrScans;
import az.fitnest.catalog.dto.dashboard.DashboardTopGymItem;
import az.fitnest.catalog.dto.dashboard.DashboardTopGymsResponse;
import az.fitnest.catalog.model.entity.AppQrCode;
import az.fitnest.catalog.model.entity.Category;
import az.fitnest.catalog.model.entity.Gym;
import az.fitnest.catalog.model.entity.GymSubscription;
import az.fitnest.catalog.repository.AppQrCodeRepository;
import az.fitnest.catalog.repository.AppQrDailyScanRepository;
import az.fitnest.catalog.repository.GymEntranceHistoryRepository;
import az.fitnest.catalog.repository.GymRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Slf4j
public class DashboardGymService {

    private static final ZoneId BAKU = ZoneId.of("Asia/Baku");

    private final GymEntranceHistoryRepository gymEntranceHistoryRepository;
    private final GymRepository gymRepository;
    private final AppQrCodeRepository appQrCodeRepository;
    private final AppQrDailyScanRepository appQrDailyScanRepository;

    public DashboardGymObligationsResponse getObligations(
            LocalDate dateFrom, LocalDate dateTo, Set<Long> excludedUserIds) {
        Period period = Period.of(dateFrom, dateTo);
        List<Long> excluded = orNobody(excludedUserIds);
        List<DashboardGymObligationItem> items = loadObligationItems(period.start(), period.end(), excluded);
        DailySeries byDay = DailySeries.of(
                gymEntranceHistoryRepository.sumObligationByDay(period.previousStart(), period.end(), excluded));
        double total = items.stream().mapToDouble(DashboardGymObligationItem::amount).sum();
        double previous = byDay.sum(period.previousFrom(), period.dayBefore());
        return new DashboardGymObligationsResponse(
                total,
                previous,
                DailySeries.changePct(total, previous),
                items,
                byDay.between(period.from(), period.to()),
                period.from().toString(),
                period.to().toString());
    }

    public DashboardQrSparklineResponse getQrSparkline(
            LocalDate dateFrom, LocalDate dateTo, Set<Long> excludedUserIds) {
        Period period = Period.of(dateFrom, dateTo);
        List<Long> excluded = orNobody(excludedUserIds);
        DailySeries byDay = DailySeries.of(
                gymEntranceHistoryRepository.countScansByDay(period.previousStart(), period.end(), excluded));
        double count = byDay.sum(period.from(), period.to());
        double previous = byDay.sum(period.previousFrom(), period.dayBefore());
        Map<String, Long> totals = appQrCodeRepository.findAll().stream()
                .collect(Collectors.toMap(AppQrCode::getMode, AppQrCode::getScanCount));
        LocalDate firstRecorded = appQrDailyScanRepository.findFirstDay();
        return new DashboardQrSparklineResponse(
                Math.round(count),
                DailySeries.changePct(count, previous),
                count >= previous,
                byDay.between(period.from(), period.to()),
                appScans("LIGHT", totals, period, firstRecorded),
                appScans("DARK", totals, period, firstRecorded),
                period.from().toString(),
                period.to().toString());
    }

    private AppQrScans appScans(String mode, Map<String, Long> totals, Period period, LocalDate firstRecorded) {
        long total = totals.getOrDefault(mode, 0L);
        if (firstRecorded == null) {
            return new AppQrScans(total, 0, null, List.of());
        }
        DailySeries byDay = DailySeries.of(
                appQrDailyScanRepository.findByDay(mode, period.previousFrom(), period.to()));
        double count = byDay.sum(period.from(), period.to());
        boolean comparable = !firstRecorded.isAfter(period.previousFrom());
        LocalDate graphFrom = firstRecorded.isAfter(period.from()) ? firstRecorded : period.from();
        return new AppQrScans(
                total,
                Math.round(count),
                comparable ? DailySeries.changePct(count, byDay.sum(period.previousFrom(), period.dayBefore())) : null,
                byDay.between(graphFrom, period.to()));
    }

    public DashboardTopGymsResponse getTopGyms(
            LocalDate dateFrom, LocalDate dateTo, int limit, Set<Long> excludedUserIds) {
        Period period = Period.of(dateFrom, dateTo);
        List<Long> excluded = orNobody(excludedUserIds);
        int capped = Math.min(Math.max(limit, 1), 50);

        List<Object[]> current = gymEntranceHistoryRepository.aggregateTopGymsByScans(
                period.start(), period.end(), excluded);
        List<Object[]> previous = gymEntranceHistoryRepository.aggregateTopGymsByScans(
                period.previousStart(), period.previousEnd(), excluded);
        current = current.subList(0, Math.min(capped, current.size()));
        Map<Long, Long> prevScans = new HashMap<>();
        for (Object[] row : previous) {
            Long gymId = (Long) row[0];
            long count = row[1] instanceof Number n ? n.longValue() : 0L;
            prevScans.put(gymId, count);
        }

        List<Long> gymIds = current.stream()
                .map(row -> (Long) row[0])
                .filter(id -> id != null)
                .distinct()
                .collect(Collectors.toList());
        Map<Long, Gym> gyms = resolveGyms(gymIds);

        List<DashboardTopGymItem> top = new ArrayList<>();
        for (Object[] row : current) {
            Long gymId = (Long) row[0];
            long qrCount = row[1] instanceof Number n ? n.longValue() : 0L;
            long unique = row[2] instanceof Number n ? n.longValue() : 0L;
            double amount = row[3] instanceof Number n ? n.doubleValue() : 0.0;
            Gym gym = gyms.get(gymId);
            String name = gym != null ? gym.getName() : "Unknown Gym";
            String category = resolveCategory(gym);
            Set<Long> packageIds = gym == null ? Set.of() : gym.getSubscriptions().stream()
                    .map(GymSubscription::getPackageId)
                    .filter(Objects::nonNull)
                    .collect(Collectors.toSet());
            top.add(new DashboardTopGymItem(gymId, name, category, packageIds, qrCount, unique, amount,
                    DailySeries.changePct(qrCount, prevScans.getOrDefault(gymId, 0L))));
        }
        return new DashboardTopGymsResponse(top, period.from().toString(), period.to().toString());
    }

    /** Every entry these customers ever made, for visit counts and what is still owed for them. */
    public List<DashboardGymEntryRecord> entriesOf(List<Long> userIds) {
        return userIds.isEmpty() ? List.of() : gymEntranceHistoryRepository.findEntriesOf(userIds).stream()
                .map(row -> new DashboardGymEntryRecord(
                        (Long) row[0], SqlValues.dateTime(row[1]), ((Number) row[2]).doubleValue()))
                .toList();
    }

    /** For NOT IN, which must not get an empty list. */
    private static List<Long> orNobody(Set<Long> userIds) {
        return userIds.isEmpty() ? List.of(-1L) : List.copyOf(userIds);
    }

    private List<DashboardGymObligationItem> loadObligationItems(
            LocalDateTime start, LocalDateTime end, List<Long> excluded) {
        List<Object[]> rows = gymEntranceHistoryRepository.aggregateObligationsByGym(start, end, excluded);
        if (rows.isEmpty()) {
            return List.of();
        }
        Map<Long, String> names = gymRepository.findNamesByIdIn(rows.stream().map(row -> (Long) row[0]).toList())
                .stream().collect(Collectors.toMap(row -> (Long) row[0], row -> (String) row[1]));
        return rows.stream()
                .map(row -> new DashboardGymObligationItem(
                        (Long) row[0],
                        names.getOrDefault((Long) row[0], "Unknown Gym"),
                        ((Number) row[1]).longValue(),
                        ((Number) row[2]).doubleValue()))
                .toList();
    }

    private Map<Long, Gym> resolveGyms(List<Long> gymIds) {
        Map<Long, Gym> map = new HashMap<>();
        if (gymIds.isEmpty()) {
            return map;
        }
        try {
            for (Gym gym : gymRepository.findWithListDetailsByIdIn(new ArrayList<>(gymIds))) {
                map.put(gym.getId(), gym);
            }
        } catch (Exception e) {
            log.warn("Failed to resolve gyms for dashboard: {}", e.getMessage());
        }
        return map;
    }

    private static String resolveCategory(Gym gym) {
        if (gym == null || gym.getMainCategories() == null || gym.getMainCategories().isEmpty()) {
            return "Zal";
        }
        Category first = gym.getMainCategories().iterator().next();
        return first != null && first.getName() != null ? first.getName() : "Zal";
    }

    /** The asked days and the equally long period just before them. */
    private record Period(LocalDate from, LocalDate to) {

        /** Microseconds, as PostgreSQL stores them; nanoseconds would round up to the next day. */
        private static final LocalTime END_OF_DAY = LocalTime.MAX.truncatedTo(ChronoUnit.MICROS);

        static Period of(LocalDate dateFrom, LocalDate dateTo) {
            LocalDate to = dateTo != null ? dateTo : LocalDate.now(BAKU);
            LocalDate from = dateFrom != null ? dateFrom : to.minusDays(29);
            return from.isAfter(to) ? new Period(to, from) : new Period(from, to);
        }

        LocalDateTime start() {
            return from.atStartOfDay();
        }

        LocalDateTime end() {
            return to.atTime(END_OF_DAY);
        }

        LocalDate dayBefore() {
            return from.minusDays(1);
        }

        LocalDate previousFrom() {
            return from.minusDays(ChronoUnit.DAYS.between(from, to) + 1);
        }

        LocalDateTime previousStart() {
            return previousFrom().atStartOfDay();
        }

        LocalDateTime previousEnd() {
            return dayBefore().atTime(END_OF_DAY);
        }
    }
}
