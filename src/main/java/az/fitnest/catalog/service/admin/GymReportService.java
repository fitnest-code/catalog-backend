package az.fitnest.catalog.service.admin;

import az.fitnest.catalog.dto.response.GymPaymentReportItem;
import az.fitnest.catalog.dto.response.GymPaymentReportPage;
import az.fitnest.catalog.dto.response.QrScansReportResponse;
import az.fitnest.catalog.model.entity.Gym;
import az.fitnest.catalog.model.entity.GymPackagePrice;
import az.fitnest.catalog.model.entity.GymSubscription;
import az.fitnest.catalog.repository.GymEntranceHistoryRepository;
import az.fitnest.catalog.repository.GymPackagePriceRepository;
import az.fitnest.catalog.repository.GymRepository;
import az.fitnest.catalog.service.PackageDirectory;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import java.text.Normalizer;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
@Slf4j
public class GymReportService {

    private static final ZoneId BAKU = ZoneId.of("Asia/Baku");

    private final GymEntranceHistoryRepository gymEntranceHistoryRepository;
    private final GymRepository gymRepository;
    private final GymPackagePriceRepository gymPackagePriceRepository;
    private final PackageDirectory packageDirectory;

    /** Successful scans in the window (default last 30 days) against the previous window of equal length. */
    public QrScansReportResponse qrScans(LocalDateTime startDate, LocalDateTime endDate) {

        LocalDateTime end = endDate != null ? endDate : LocalDateTime.now();
        LocalDateTime start = startDate != null ? startDate : end.minusDays(30);

        long count = gymEntranceHistoryRepository.countSuccessfulBetween(start, end);

        // Previous equal-length window for MoM/DoD trend without a second chart series.
        long days = Math.max(1, java.time.Duration.between(start, end).toDays());
        LocalDateTime prevEnd = start;
        LocalDateTime prevStart = start.minusDays(days);
        long prevCount = gymEntranceHistoryRepository.countSuccessfulBetween(prevStart, prevEnd);

        double pctChange = 0.0;
        if (prevCount > 0) {
            pctChange = ((count - prevCount) * 100.0) / prevCount;
        } else if (count > 0) {
            pctChange = 100.0;
        }

        return new QrScansReportResponse(count, Math.abs(pctChange), count >= prevCount);
    }

    /** Payable (amount &gt; 0) successful entries per gym and charged gym tier. */
    public List<GymPaymentReportItem> gymPayments(LocalDateTime startDate, LocalDateTime endDate) {

        LocalDateTime start = startDate != null ? startDate : LocalDateTime.now().minusDays(30);
        LocalDateTime end = endDate != null ? endDate : LocalDateTime.now();

        List<Object[]> rawReport = gymEntranceHistoryRepository.getGymPaymentsReport(start, end);

        Set<Long> gymIds = rawReport.stream().map(row -> (Long) row[0]).collect(Collectors.toSet());
        Set<Long> historyPackageIds = rawReport.stream()
                .map(row -> (Long) row[1])
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        Map<Long, Gym> gymsMap = new HashMap<>();
        if (!gymIds.isEmpty()) {
            try {
                var gymsWithDetails = gymRepository.findWithListDetailsByIdIn(new ArrayList<>(gymIds));
                for (var gym : gymsWithDetails) {
                    gymsMap.put(gym.getId(), gym);
                }
            } catch (Exception e) {
                log.warn("Failed to fetch gyms with details via entity graph: {}", e.getMessage());
            }
        }

        // Collect gym subscription package IDs (entry-price tiers) + history package IDs for name lookup.
        Set<Long> packageIdsToResolve = new HashSet<>(historyPackageIds);
        for (Gym gym : gymsMap.values()) {
            if (gym.getSubscriptions() == null) {
                continue;
            }
            for (GymSubscription sub : gym.getSubscriptions()) {
                if (sub.getPackageId() != null) {
                    packageIdsToResolve.add(sub.getPackageId());
                }
            }
        }

        Map<Long, String> packageNamesMap = resolvePackageNames(packageIdsToResolve);

        // Rebuild by (gymId, entryPricePackageId) so "Zalın Abunəliyi" is the charged gym tier,
        // not the visiting member's subscription (history.packageId).
        Map<String, Aggregate> aggregates = new LinkedHashMap<>();
        for (Object[] row : rawReport) {
            Long gymId = (Long) row[0];
            long count = ((Number) row[2]).longValue();
            double sumAmount = ((Number) row[3]).doubleValue();

            // Payment-obligation report: zero-amount visits are not payable.
            if (sumAmount <= 0.0001) {
                continue;
            }

            Gym gym = gymsMap.get(gymId);
            String gymName = gym != null ? gym.getName() : "Unknown Gym";
            double averagePrice = count > 0 ? sumAmount / count : 0.0;

            // history.packageId (row[1]) is the member's subscription — ignored for the badge.
            ResolvedTier tier = resolveEntryTier(gymId, gym, averagePrice, packageNamesMap);

            String key = gymId + "|" + (tier.packageId() != null ? tier.packageId() : "na")
                    + "|" + tier.subscriptionName();
            Aggregate agg = aggregates.computeIfAbsent(key,
                    k -> new Aggregate(gymId, tier.packageId(), gymName, tier.subscriptionName()));
            agg.qrCount += count;
            agg.amount += sumAmount;
        }

        long idCounter = 1;
        List<GymPaymentReportItem> responseList = new ArrayList<>();
        for (Aggregate agg : aggregates.values()) {
            if (agg.amount <= 0.0001) {
                continue;
            }
            responseList.add(new GymPaymentReportItem(
                    idCounter++,
                    agg.gymId,
                    agg.packageId,
                    agg.gymName,
                    agg.qrCount,
                    agg.subscriptionName,
                    agg.amount,
                    agg.amount));
        }

        return responseList;
    }

    /** Tier words per plan, checked in this order (same rule as the admin's planTier). */
    private static final List<Map.Entry<String, List<String>>> TIER_WORDS = List.of(
            Map.entry("platinum", List.of("platin", "платин")),
            Map.entry("gold", List.of("gold", "qizil", "золот")),
            Map.entry("silver", List.of("silver", "gumus", "серебр")),
            Map.entry("bronze", List.of("bronz", "burunc", "бронз")));

    /**
     * {@link #gymPayments} narrowed by gym name ({@code q}, case and Azerbaijani letters ignored) and plan tier
     * ({@code subscription}: bronze, silver, gold or platinum; a name of none of them counts as bronze, as the
     * admin shows it), then one page of it. Size is 1..100.
     */
    public GymPaymentReportPage gymPaymentsPage(LocalDateTime startDate, LocalDateTime endDate,
                                                String q, String subscription, int page, int size) {
        String wanted = q == null || q.isBlank() ? null : fold(q);
        String tier = subscription == null || subscription.isBlank() ? null : subscription.trim().toLowerCase(Locale.ROOT);
        List<GymPaymentReportItem> rows = gymPayments(startDate, endDate).stream()
                .filter(row -> wanted == null || (row.gymName() != null && fold(row.gymName()).contains(wanted)))
                .filter(row -> tier == null || tier.equals(tierOf(row.subscription())))
                .toList();
        int safeSize = Math.min(Math.max(size, 1), 100);
        int safePage = Math.max(page, 0);
        int from = (int) Math.min((long) safePage * safeSize, rows.size());
        int to = Math.min(from + safeSize, rows.size());
        return new GymPaymentReportPage(rows.subList(from, to), safePage, safeSize, rows.size(),
                (rows.size() + safeSize - 1) / safeSize,
                rows.stream().mapToLong(GymPaymentReportItem::qrCount).sum(),
                rows.stream().mapToDouble(GymPaymentReportItem::baseAmount).sum());
    }

    static String tierOf(String name) {
        String n = name == null ? "" : fold(name);
        return TIER_WORDS.stream().filter(e -> e.getValue().stream().anyMatch(n::contains))
                .map(Map.Entry::getKey).findFirst().orElse("bronze");
    }

    /** Lower case without Azerbaijani marks (İ/ı→i, ş→s, ə→e...), so "idman" finds "İdman". */
    static String fold(String value) {
        return Normalizer.normalize(value.trim().toLowerCase(Locale.ROOT), Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "").replace('ı', 'i').replace('ə', 'e');
    }

    /**
     * Resolve "Zalın Abunəliyi" from gym tariffs dynamically:
     * 1) included {@code gym_package_price.single_price} matching the charged average
     * 2) {@code gym_subscriptions.daily_price} matching the average
     * 3) sole / cheapest subscription offer
     * Never labels the column from the visitor's membership package alone.
     */
    private ResolvedTier resolveEntryTier(
            Long gymId,
            Gym gym,
            double averagePrice,
            Map<Long, String> packageNamesMap) {
        Map<Long, GymPackagePrice> includedPrices = latestIncludedPrices(gymId);
        Optional<Map.Entry<Long, GymPackagePrice>> priceMatch = includedPrices.entrySet().stream()
                .filter(e -> e.getValue().getSinglePrice() != null
                        && Math.abs(e.getValue().getSinglePrice() - averagePrice) < 0.01)
                .findFirst();
        if (priceMatch.isPresent()) {
            Long pkgId = priceMatch.get().getKey();
            String name = packageNamesMap.get(pkgId);
            if (name != null && !name.isBlank()) {
                return new ResolvedTier(pkgId, name);
            }
        }

        if (gym != null && gym.getSubscriptions() != null && !gym.getSubscriptions().isEmpty()) {
            Optional<GymSubscription> matched = gym.getSubscriptions().stream()
                    .filter(sub -> sub.getDailyPrice() != null
                            && Math.abs(sub.getDailyPrice() - averagePrice) < 0.01)
                    // Prefer packages that are included entry offers when several share a price.
                    .sorted(Comparator.comparing((GymSubscription sub) ->
                            !includedPrices.containsKey(sub.getPackageId())))
                    .findFirst();
            if (matched.isPresent()) {
                ResolvedTier tier = namedTier(matched.get().getPackageId(), packageNamesMap);
                if (tier != null) {
                    return tier;
                }
            }
            if (gym.getSubscriptions().size() == 1) {
                ResolvedTier only = namedTier(
                        gym.getSubscriptions().iterator().next().getPackageId(), packageNamesMap);
                if (only != null) {
                    return only;
                }
            }
            Optional<GymSubscription> cheapest = gym.getSubscriptions().stream()
                    .filter(sub -> sub.getDailyPrice() != null && sub.getPackageId() != null)
                    .min(Comparator.comparingDouble(GymSubscription::getDailyPrice));
            if (cheapest.isPresent()) {
                ResolvedTier tier = namedTier(cheapest.get().getPackageId(), packageNamesMap);
                if (tier != null) {
                    return tier;
                }
            }
        }

        if (!includedPrices.isEmpty()) {
            Long firstIncluded = includedPrices.keySet().iterator().next();
            ResolvedTier tier = namedTier(firstIncluded, packageNamesMap);
            if (tier != null) {
                return tier;
            }
        }
        return new ResolvedTier(null, "N/A");
    }

    /** Latest effective included package-price row per packageId for a gym. */
    private Map<Long, GymPackagePrice> latestIncludedPrices(Long gymId) {
        Map<Long, GymPackagePrice> latest = new LinkedHashMap<>();
        if (gymId == null) {
            return latest;
        }
        LocalDate today = LocalDate.now(BAKU);
        List<GymPackagePrice> rows = gymPackagePriceRepository
                .findByGymIdAndEffectiveFromLessThanEqualOrderByEffectiveFromDescPackageIdAsc(gymId, today);
        for (GymPackagePrice row : rows) {
            if (row == null || row.getPackageId() == null) {
                continue;
            }
            if (!Boolean.TRUE.equals(row.getIncluded())) {
                continue;
            }
            latest.putIfAbsent(row.getPackageId(), row);
        }
        return latest;
    }

    private static ResolvedTier namedTier(Long packageId, Map<Long, String> packageNamesMap) {
        if (packageId == null) {
            return null;
        }
        String name = packageNamesMap.get(packageId);
        if (name == null || name.isBlank()) {
            return null;
        }
        return new ResolvedTier(packageId, name);
    }

    private Map<Long, String> resolvePackageNames(Set<Long> packageIds) {
        Map<Long, String> names = new HashMap<>();
        packageDirectory.knownInfosByIds(packageIds).forEach((id, info) -> names.put(id, info.getName()));
        return names;
    }

    private record ResolvedTier(Long packageId, String subscriptionName) {}

    private static final class Aggregate {
        final Long gymId;
        final Long packageId;
        final String gymName;
        final String subscriptionName;
        long qrCount;
        double amount;

        Aggregate(Long gymId, Long packageId, String gymName, String subscriptionName) {
            this.gymId = gymId;
            this.packageId = packageId;
            this.gymName = gymName;
            this.subscriptionName = subscriptionName;
        }
    }
}
