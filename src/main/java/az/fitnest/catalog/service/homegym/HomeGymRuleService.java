package az.fitnest.catalog.service.homegym;

import az.fitnest.catalog.dto.v4.GymMembershipPolicyV4;
import az.fitnest.catalog.model.entity.Gym;
import az.fitnest.catalog.model.entity.GymMembershipPolicyV4Entity;
import az.fitnest.catalog.model.entity.GymPackagePrice;
import az.fitnest.catalog.service.category.CategoryEntryPriceResolver;
import az.fitnest.catalog.model.entity.GymSubscription;
import az.fitnest.catalog.model.entity.GymTimeSlotRule;
import az.fitnest.catalog.repository.GymMembershipPolicyV4Repository;
import az.fitnest.catalog.repository.GymPackagePriceRepository;
import az.fitnest.catalog.repository.GymTimeSlotRuleRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;

/**
 * Resolves home-gym package hierarchy, time-slot rules and price snapshots for
 * catalog (spec R1/R14/R15/R17/R18). Order-backend remains the source of truth
 * for visit decisions; catalog only prepares the snapshots passed over gRPC.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class HomeGymRuleService {

    public static final ZoneId BAKU = ZoneId.of("Asia/Baku");
    private static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter.ofPattern("HH:mm");
    private static final Set<String> ALL_DAYS = Set.of(
            "MONDAY", "TUESDAY", "WEDNESDAY", "THURSDAY", "FRIDAY", "SATURDAY", "SUNDAY");

    private final GymPackagePriceRepository packagePriceRepository;
    private final GymTimeSlotRuleRepository timeSlotRuleRepository;
    private final az.fitnest.catalog.service.PackageDirectory packageDirectory;
    private final GymMembershipPolicyV4Repository membershipPolicyRepository;
    private final ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules();

    public record PackageContext(Long packageId, String name, int rank, List<Long> eligiblePackageIds) {
    }

    private record PolicyTier(boolean included, boolean primaryEnabled) {
    }

    public record PriceSnapshot(String pricePackageName, Double singlePrice, Double unlimitedPrice) {
    }

    /**
     * Read-only pre-purchase view of the home-gym hierarchy for one gym.
     * {@code minTier} is null when the master switch is off or no offered package is enabled.
     * {@code eligibleForRequestedTier} is only set when the caller supplied a package/tier.
     */
    public record HomeGymInfo(GymMembershipPolicyV4.Tier minTier,
                              List<GymMembershipPolicyV4.Tier> tiers,
                              Boolean eligibleForRequestedTier) {
        static HomeGymInfo none(Integer requestedRank) {
            return new HomeGymInfo(null, List.of(), requestedRank == null ? null : Boolean.FALSE);
        }

        public boolean eligible() {
            return minTier != null;
        }
    }

    public record CheckInResolution(boolean allowed, String reason, Long ruleId, String pricePackageName,
                                    Double singlePrice, Double unlimitedPrice, String availableHours) {
        public static CheckInResolution rejected(String reason, String availableHours) {
            return new CheckInResolution(false, reason, null, null, null, null, availableHours);
        }
    }

    public PackageContext packageContext(Long packageId) {
        if (packageId == null) {
            return new PackageContext(null, null, 0, List.of());
        }
        PackageContext resolved = loadPackageContext(packageId);
        if (resolved == null) {
            // Order-backend did not answer and nothing was known: degrade for this call only, never remember it.
            return new PackageContext(packageId, null, 0, List.of(packageId));
        }
        return resolved;
    }

    private PackageContext loadPackageContext(Long packageId) {
        List<az.fitnest.order.grpc.SubscriptionPackageInfo> plans;
        try {
            plans = packageDirectory.gymPlans();
        } catch (Exception e) {
            return null;
        }
        String name = null;
        for (var plan : plans) {
            if (plan.getPackageId() == packageId.longValue()) {
                name = plan.getName();
                break;
            }
        }
        if (name == null) {
            try {
                var infos = packageDirectory.infosByIds(List.of(packageId));
                if (!infos.isEmpty()) {
                    name = infos.get(packageId).getName();
                }
            } catch (Exception ignored) {
                // fall through with unknown rank
            }
        }
        int rank = az.fitnest.catalog.util.MembershipTier.rankOf(name);
        List<Long> eligible = new ArrayList<>();
        for (var plan : plans) {
            if (az.fitnest.catalog.util.MembershipTier.rankOf(plan.getName()) <= rank) {
                eligible.add(plan.getPackageId());
            }
        }
        if (!eligible.contains(packageId)) {
            eligible.add(packageId);
        }
        return new PackageContext(packageId, name, rank, List.copyOf(eligible));
    }

    public List<Long> eligiblePackageIds(Long packageId) {
        List<Long> ids = packageContext(packageId).eligiblePackageIds();
        return ids.isEmpty() ? List.of(-1L) : ids;
    }

    public boolean supportsPackage(Gym gym, PackageContext context) {
        if (gym == null || gym.getSubscriptions() == null || context == null
                || context.eligiblePackageIds().isEmpty()) {
            return false;
        }
        for (GymSubscription subscription : gym.getSubscriptions()) {
            if (subscription.getPackageId() != null
                    && context.eligiblePackageIds().contains(subscription.getPackageId())) {
                return true;
            }
        }
        return false;
    }

    /**
     * R18 master switch plus the package-level switches on the latest price rows.
     * A gym that is not sold in the subscriber's own package follows its highest lower one.
     */
    public boolean isHomeEligible(Gym gym, Long packageId) {
        if (gym == null || Boolean.FALSE.equals(gym.getHomeEligible())) {
            return false;
        }
        return homeEligibleGymIds(List.of(gym), packageId).contains(gym.getId());
    }

    /** Batch form of {@link #isHomeEligible}: one price and one policy query for the whole list. */
    public Set<Long> homeEligibleGymIds(Collection<Gym> gyms, Long packageId) {
        PackageContext context = packageId == null ? null : packageContext(packageId);
        Integer requestedRank = context != null && context.rank() > 0 ? context.rank() : null;
        Map<Long, HomeGymInfo> infoByGym = homeGymInfoByGym(gyms, requestedRank);
        return gyms.stream()
                .filter(gym -> {
                    HomeGymInfo info = infoByGym.get(gym.getId());
                    if (info == null) {
                        return false;
                    }
                    // Tier gate plus the gym offering a package in the hierarchy.
                    return context == null ? info.eligible()
                            : Boolean.TRUE.equals(info.eligibleForRequestedTier()) && supportsPackage(gym, context);
                })
                .map(Gym::getId)
                .collect(Collectors.toSet());
    }

    /**
     * Package IDs whose tier rank is at or below {@code rank}. Used to SQL-prefilter
     * pre-purchase home-eligible lists the same way post-purchase listing uses the hierarchy.
     */
    public List<Long> packageIdsAtOrBelowRank(int rank) {
        if (rank <= 0) {
            return List.of(-1L);
        }
        List<Long> ids = new ArrayList<>();
        try {
            for (var plan : packageDirectory.gymPlans()) {
                if (az.fitnest.catalog.util.MembershipTier.rankOf(plan.getName()) > 0 && az.fitnest.catalog.util.MembershipTier.rankOf(plan.getName()) <= rank) {
                    ids.add(plan.getPackageId());
                }
            }
        } catch (Exception ignored) {
            return List.of(-1L);
        }
        return ids.isEmpty() ? List.of(-1L) : List.copyOf(ids);
    }

    public HomeGymInfo homeGymInfo(Gym gym) {
        return homeGymInfo(gym, null);
    }

    public HomeGymInfo homeGymInfo(Gym gym, Integer requestedRank) {
        if (gym == null || gym.getId() == null) {
            return HomeGymInfo.none(requestedRank);
        }
        return homeGymInfoByGym(List.of(gym), requestedRank)
                .getOrDefault(gym.getId(), HomeGymInfo.none(requestedRank));
    }

    public Map<Long, HomeGymInfo> homeGymInfoByGym(Collection<Gym> gyms) {
        return homeGymInfoByGym(gyms, null);
    }

    /**
     * Batch variant used by list endpoints so one query resolves the latest price row
     * for every gym instead of one query per gym/package pair.
     */
    public Map<Long, HomeGymInfo> homeGymInfoByGym(Collection<Gym> gyms, Integer requestedRank) {
        if (gyms == null || gyms.isEmpty()) {
            return Map.of();
        }
        List<Long> gymIds = gyms.stream()
                .filter(Objects::nonNull)
                .map(Gym::getId)
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        Map<Long, Map<Long, GymPackagePrice>> latestPrices = gymIds.isEmpty()
                ? Map.of()
                : packagePriceRepository
                        .findLatestByGymIdIn(gymIds, LocalDate.now(BAKU))
                        .stream()
                        .filter(row -> row.getGym() != null && row.getGym().getId() != null
                                && row.getPackageId() != null)
                        .collect(Collectors.groupingBy(
                                row -> row.getGym().getId(),
                                Collectors.toMap(GymPackagePrice::getPackageId, row -> row,
                                        (first, second) -> first)));
        // V4 primaryEnabled is the admin source of truth; price.home_eligible can lag until sync.
        Map<Long, Map<Integer, PolicyTier>> policyByGym = loadPolicyByRank(gymIds);
        Map<Long, HomeGymInfo> result = new HashMap<>();
        for (Gym gym : gyms) {
            if (gym == null || gym.getId() == null) {
                continue;
            }
            result.put(gym.getId(), computeHomeGymInfo(gym,
                    latestPrices.getOrDefault(gym.getId(), Map.of()),
                    policyByGym.get(gym.getId()),
                    requestedRank));
        }
        return result;
    }

    private HomeGymInfo computeHomeGymInfo(Gym gym, Map<Long, GymPackagePrice> latestPrices,
                                           Map<Integer, PolicyTier> policyByRank,
                                           Integer requestedRank) {
        if (Boolean.FALSE.equals(gym.getHomeEligible())) {
            return HomeGymInfo.none(requestedRank);
        }
        TreeMap<Integer, Long> offeredByRank = new TreeMap<>();
        if (gym.getSubscriptions() != null) {
            for (GymSubscription subscription : gym.getSubscriptions()) {
                Long packageId = subscription == null ? null : subscription.getPackageId();
                if (packageId == null) {
                    continue;
                }
                int rank = packageContext(packageId).rank();
                // Unknown tiers fail closed: they cannot be mapped to a public tier.
                if (rank > 0) {
                    offeredByRank.putIfAbsent(rank, packageId);
                }
            }
        }
        // When V4 lists a primary-enabled tier that has no subscription row yet, still offer it
        // so admin primary-on is visible before syncIncludedSubscriptions catches up.
        if (policyByRank != null) {
            for (Map.Entry<Integer, PolicyTier> entry : policyByRank.entrySet()) {
                if (entry.getValue().primaryEnabled()) {
                    offeredByRank.putIfAbsent(entry.getKey(), null);
                }
            }
        }
        // minTier = lowest offered tier with primary still on. A higher tier with primary
        // off must not wipe a lower enabled tier (Qala Gold on / Platinum off).
        Integer minRank = null;
        for (Map.Entry<Integer, Long> entry : offeredByRank.entrySet()) {
            if (!isPrimaryDisabled(entry.getKey(), entry.getValue(), latestPrices, policyByRank)) {
                minRank = entry.getKey();
                break;
            }
        }
        if (minRank == null) {
            return HomeGymInfo.none(requestedRank);
        }
        GymMembershipPolicyV4.Tier minTier = tierOfRank(minRank);
        // Badge / chips: upward-closed from minTier, but skip tiers admin explicitly
        // turned off (V4 primaryEnabled=false or price home_eligible=false).
        List<GymMembershipPolicyV4.Tier> tiers = new ArrayList<>();
        for (GymMembershipPolicyV4.Tier tier : GymMembershipPolicyV4.Tier.values()) {
            int rank = tierRank(tier);
            if (rank < minRank) {
                continue;
            }
            Long packageId = offeredByRank.get(rank);
            if (isPrimaryDisabled(rank, packageId, latestPrices, policyByRank)) {
                continue;
            }
            tiers.add(tier);
        }
        Boolean eligibleForRequestedTier = null;
        if (requestedRank != null) {
            // Same inheritance as the V4 quote: the package's own switch when the gym is sold in it,
            // otherwise the switch of the highest lower package it is sold in.
            int soldRank = requestedRank;
            while (soldRank > 0 && !isSoldInTier(soldRank, offeredByRank, latestPrices, policyByRank)) {
                soldRank--;
            }
            eligibleForRequestedTier = soldRank > 0
                    && !isPrimaryDisabled(soldRank, offeredByRank.get(soldRank), latestPrices, policyByRank);
        }
        return new HomeGymInfo(minTier, List.copyOf(tiers), eligibleForRequestedTier);
    }

    /**
     * Prefer V4 {@code primaryEnabled} when a policy row exists for that rank; otherwise fall back
     * to the mirrored price flags. Missing price row is not an explicit off (legacy upward-closed).
     */
    private static boolean isPrimaryDisabled(int rank, Long packageId,
                                             Map<Long, GymPackagePrice> latestPrices,
                                             Map<Integer, PolicyTier> policyByRank) {
        if (policyByRank != null && policyByRank.containsKey(rank)) {
            return !policyByRank.get(rank).primaryEnabled();
        }
        if (packageId == null) {
            return false;
        }
        GymPackagePrice price = latestPrices.get(packageId);
        return price != null && (Boolean.FALSE.equals(price.getIncluded())
                || Boolean.FALSE.equals(price.getHomeEligible()));
    }

    /** False for the "not included" rows the admin panel stores for packages the gym is not sold in. */
    private static boolean isSoldInTier(int rank, Map<Integer, Long> offeredByRank,
                                        Map<Long, GymPackagePrice> latestPrices,
                                        Map<Integer, PolicyTier> policyByRank) {
        if (policyByRank != null && policyByRank.containsKey(rank)) {
            return policyByRank.get(rank).included();
        }
        if (!offeredByRank.containsKey(rank)) {
            return false;
        }
        GymPackagePrice price = latestPrices.get(offeredByRank.get(rank));
        return price == null || !Boolean.FALSE.equals(price.getIncluded());
    }

    /** rank → membership switches for gyms that have a V4 membership policy. */
    private Map<Long, Map<Integer, PolicyTier>> loadPolicyByRank(List<Long> gymIds) {
        if (gymIds == null || gymIds.isEmpty() || membershipPolicyRepository == null) {
            return Map.of();
        }
        Map<Long, Map<Integer, PolicyTier>> out = new HashMap<>();
        for (GymMembershipPolicyV4Entity row : membershipPolicyRepository.findAllById(gymIds)) {
            if (row == null || row.getGymId() == null) {
                continue;
            }
            Map<Integer, PolicyTier> byRank = decodePolicyByRank(row.getPayload());
            if (!byRank.isEmpty()) {
                out.put(row.getGymId(), byRank);
            }
        }
        return out;
    }

    private Map<Integer, PolicyTier> decodePolicyByRank(String payload) {
        if (payload == null || payload.isBlank()) {
            return Map.of();
        }
        try {
            JsonNode packages = objectMapper.readTree(payload).path("packages");
            if (!packages.isArray()) {
                return Map.of();
            }
            Map<Integer, PolicyTier> byRank = new HashMap<>();
            for (JsonNode pkg : packages) {
                GymMembershipPolicyV4.Tier tier = null;
                String tierName = pkg.path("tier").asText(null);
                if (tierName != null && !tierName.isBlank()) {
                    try {
                        tier = GymMembershipPolicyV4.Tier.valueOf(tierName);
                    } catch (IllegalArgumentException ignored) {
                        // unknown tier label — skip
                    }
                }
                if (tier == null) {
                    continue;
                }
                boolean primaryEnabled = pkg.path("primaryEnabled").asBoolean(false);
                byRank.put(tierRank(tier),
                        new PolicyTier(primaryEnabled || pkg.path("included").asBoolean(true), primaryEnabled));
            }
            return byRank;
        } catch (Exception ignored) {
            return Map.of();
        }
    }

    public static int tierRank(GymMembershipPolicyV4.Tier tier) {
        return tier == null ? 0 : tier.ordinal() + 1;
    }

    private static GymMembershipPolicyV4.Tier tierOfRank(int rank) {
        GymMembershipPolicyV4.Tier[] tiers = GymMembershipPolicyV4.Tier.values();
        return rank >= 1 && rank <= tiers.length ? tiers[rank - 1] : null;
    }

    /**
     * R14/R15: resolve the matching rule and the price snapshot before the order call.
     */
    public CheckInResolution resolveForCheckIn(Gym gym, PackageContext context, LocalDateTime now) {
        LocalDate today = now.toLocalDate();
        List<GymTimeSlotRule> rules = effectiveRules(gym, today);
        String availableHours = computeAvailableHours(rules, context);
        if (rules.isEmpty()) {
            // Higher-tier subscribers may enter a lower-tier home gym; price from the gym's
            // offered package, not a V4 stub row for the subscriber's unused tier (Shark/Silver→0).
            PriceSnapshot price = entryPrice(gym, context, null, today);
            return new CheckInResolution(true, null, null, price.pricePackageName(),
                    price.singlePrice(), price.unlimitedPrice(), null);
        }

        List<GymTimeSlotRule> matching = rules.stream()
                .filter(rule -> matchesWeekday(rule, now.getDayOfWeek()))
                .filter(rule -> matchesTime(rule, now.toLocalTime()))
                .toList();
        if (matching.isEmpty()) {
            return CheckInResolution.rejected("OUTSIDE_HOURS", availableHours);
        }

        List<GymTimeSlotRule> allowed = matching.stream()
                .filter(rule -> isPackageAllowed(rule, context))
                .sorted(Comparator
                        .comparing((GymTimeSlotRule rule) -> !hasExplicitPackages(rule))
                        .thenComparing(GymTimeSlotRule::getEffectiveFrom,
                                Comparator.nullsLast(Comparator.reverseOrder()))
                        .thenComparing(GymTimeSlotRule::getId,
                                Comparator.nullsLast(Comparator.reverseOrder())))
                .toList();
        if (allowed.isEmpty()) {
            return CheckInResolution.rejected("TIER", availableHours);
        }

        GymTimeSlotRule rule = allowed.get(0);
        PriceSnapshot price = entryPrice(gym, context, rule.getPricePackageId(), today);
        return new CheckInResolution(true, null, rule.getId(), price.pricePackageName(),
                price.singlePrice(), price.unlimitedPrice(), availableHours);
    }

    /**
     * A single entry costs the gym's lowest package, whatever the subscriber's own one is. The package name and
     * monthly price stay the subscriber's: home-gym settlement reads them. A time slot with its own price package,
     * and gyms that keep each package's own price, are unchanged.
     */
    private PriceSnapshot entryPrice(Gym gym, PackageContext context, Long explicitPricePackageId, LocalDate date) {
        PriceSnapshot own = priceFor(gym, resolveEntryPricePackageId(gym, context, explicitPricePackageId), date);
        if (explicitPricePackageId != null || context == null || CategoryEntryPriceResolver.keepsOwnPackagePrice(gym)) {
            return own;
        }
        return candidateEntryPackageIds(gym).stream()
                .filter(id -> context.eligiblePackageIds().contains(id) && hasUsableEntryPrice(gym, id))
                .sorted(Comparator.comparingInt(id -> packageContext(id).rank()))
                .map(id -> priceFor(gym, id, date).singlePrice())
                .filter(single -> single > 0)
                .findFirst()
                .map(single -> new PriceSnapshot(own.pricePackageName(), single, own.unlimitedPrice()))
                .orElse(own);
    }

    /**
     * Chooses which package tariff to snapshot for a check-in.
     * Explicit time-slot {@code pricePackageId} always wins. Otherwise use the subscriber's
     * package when the gym has a real offer for it; if not (common for upward-closed home gyms
     * that only sell Bronze), use the highest-rank offered package at or below the subscriber.
     */
    private Long resolveEntryPricePackageId(Gym gym, PackageContext context, Long explicitPricePackageId) {
        if (explicitPricePackageId != null) {
            return explicitPricePackageId;
        }
        if (context == null || context.packageId() == null) {
            return null;
        }
        if (hasUsableEntryPrice(gym, context.packageId())) {
            return context.packageId();
        }
        // Highest-rank usable tariff at or below the subscriber: scan included package-price
        // rows and subscription offers. Never fall back to a stub tier just because it matches
        // the member's package id.
        Long best = null;
        int bestRank = -1;
        for (Long candidateId : candidateEntryPackageIds(gym)) {
            if (candidateId == null || !context.eligiblePackageIds().contains(candidateId)) {
                continue;
            }
            if (!hasUsableEntryPrice(gym, candidateId)) {
                continue;
            }
            int rank = packageContext(candidateId).rank();
            if (rank > bestRank) {
                bestRank = rank;
                best = candidateId;
            }
        }
        return best;
    }

    /** Package ids that might carry an entry tariff for this gym (prices + subscriptions). */
    private Set<Long> candidateEntryPackageIds(Gym gym) {
        Set<Long> ids = new java.util.LinkedHashSet<>();
        if (gym == null || gym.getId() == null) {
            return ids;
        }
        for (GymPackagePrice row : packagePriceRepository.findByGymIdOrderByEffectiveFromDescPackageIdAsc(gym.getId())) {
            if (row != null && row.getPackageId() != null) {
                ids.add(row.getPackageId());
            }
        }
        if (gym.getSubscriptions() != null) {
            for (GymSubscription subscription : gym.getSubscriptions()) {
                if (subscription != null && subscription.getPackageId() != null) {
                    ids.add(subscription.getPackageId());
                }
            }
        }
        return ids;
    }

    /**
     * True when the gym has a real entry tariff for {@code packageId}.
     * <ul>
     *   <li>{@code gym_package_price.included=true} → usable</li>
     *   <li>{@code gym_package_price.included=false} → stub, never usable (even if a leftover
     *       {@code gym_subscriptions.daily_price} exists for that package id)</li>
     *   <li>no package-price row → usable only via subscription daily_price</li>
     * </ul>
     * Dynamic for every gym: driven only by included flags / offers, not gym or tier names.
     */
    private boolean hasUsableEntryPrice(Gym gym, Long packageId) {
        if (gym == null || packageId == null) {
            return false;
        }
        GymPackagePrice row = latestPrice(gym.getId(), packageId);
        if (row != null && Boolean.TRUE.equals(row.getIncluded())) {
            return true;
        }
        // Explicit non-included package-price row = stub tariff, not an entry offer.
        if (row != null && Boolean.FALSE.equals(row.getIncluded())) {
            return false;
        }
        if (gym.getSubscriptions() != null) {
            for (GymSubscription subscription : gym.getSubscriptions()) {
                if (subscription != null
                        && packageId.equals(subscription.getPackageId())
                        && subscription.getDailyPrice() != null) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Hours during which the subscriber's package can enter the gym. {@code null}
     * means no restriction (no rules, or a rule allowing the package all day).
     */
    public String availableHours(Gym gym, PackageContext context) {
        return computeAvailableHours(effectiveRules(gym, LocalDate.now(BAKU)), context);
    }

    /**
     * The admin panel saves time limits into the V4 membership policy; when the limit is on there,
     * it replaces the legacy {@code gym_time_slot_rule} rows (R14/R15).
     */
    private List<GymTimeSlotRule> effectiveRules(Gym gym, LocalDate date) {
        GymMembershipPolicyV4 policy = timeLimitedPolicy(gym.getId());
        if (policy == null) {
            return timeSlotRuleRepository.findEffectiveRules(gym.getId(), date);
        }
        List<GymTimeSlotRule> rules = new ArrayList<>();
        for (GymMembershipPolicyV4.TimeRule source : policy.timeRules()) {
            GymTimeSlotRule rule = new GymTimeSlotRule();
            rule.setWeekdays(source.days().stream().map(DayOfWeek::name).collect(Collectors.joining(",")));
            rule.setStartTime(source.start());
            // The admin UI stores "until end of day" as 00:00.
            rule.setEndTime(source.end().equals(LocalTime.MIDNIGHT) ? LocalTime.of(23, 59) : source.end());
            // An allowed tier also admits every higher one.
            rule.setAllowedPackageIds(policy.packages().stream()
                    .filter(member -> source.allowedTiers().stream()
                            .anyMatch(tier -> tier.ordinal() <= member.tier().ordinal()))
                    .map(GymMembershipPolicyV4.PackageRule::packageId)
                    .collect(Collectors.toCollection(java.util.LinkedHashSet::new)));
            rule.setPricePackageId(policy.packages().stream()
                    .filter(member -> member.tier() == source.priceTier())
                    .map(GymMembershipPolicyV4.PackageRule::packageId)
                    .findFirst()
                    .orElse(null));
            rules.add(rule);
        }
        return rules;
    }

    private GymMembershipPolicyV4 timeLimitedPolicy(Long gymId) {
        String payload = membershipPolicyRepository.findById(gymId)
                .map(GymMembershipPolicyV4Entity::getPayload)
                .orElse(null);
        if (payload == null || payload.isBlank()) {
            return null;
        }
        try {
            GymMembershipPolicyV4 policy = objectMapper.readValue(payload, GymMembershipPolicyV4.class);
            return policy.timeRulesEnabled() && policy.timeRules() != null && !policy.timeRules().isEmpty()
                    ? policy : null;
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new IllegalStateException("Unreadable membership policy of gym " + gymId, e);
        }
    }

    private String computeAvailableHours(List<GymTimeSlotRule> rules, PackageContext context) {
        if (rules == null || rules.isEmpty()) {
            return null;
        }
        boolean unrestricted = rules.stream()
                .filter(rule -> isPackageAllowed(rule, context))
                .anyMatch(rule -> isAllDay(rule) && coversEveryDay(rule));
        if (unrestricted) {
            return null;
        }
        List<String> windows = new ArrayList<>();
        for (GymTimeSlotRule rule : rules) {
            if (!isPackageAllowed(rule, context) || isAllDay(rule)) {
                continue;
            }
            String window = formatWindow(rule);
            if (window != null && !windows.contains(window)) {
                windows.add(window);
            }
        }
        if (windows.isEmpty()) {
            return null;
        }
        return String.join(", ", windows);
    }

    private PriceSnapshot priceFor(Gym gym, Long pricePackageId, LocalDate date) {
        if (pricePackageId == null) {
            return new PriceSnapshot(null, 0.0, 0.0);
        }
        String packageName = packageContext(pricePackageId).name();
        GymPackagePrice row = latestPrice(gym.getId(), pricePackageId);
        Double single = null;
        Double unlimited = null;
        // Only trust included package-price rows. Stubs (included=false, often 0 ₼) must not
        // override the real subscription daily_price / offered-tier fallback.
        if (row != null && !Boolean.FALSE.equals(row.getIncluded())) {
            single = row.getSinglePrice();
            unlimited = row.getUnlimitedPrice();
        }
        if (single == null || unlimited == null) {
            Double dailyPrice = null;
            if (gym.getSubscriptions() != null) {
                for (GymSubscription subscription : gym.getSubscriptions()) {
                    if (subscription.getPackageId() != null
                            && subscription.getPackageId().equals(pricePackageId)) {
                        dailyPrice = subscription.getDailyPrice();
                        break;
                    }
                }
            }
            if (single == null) {
                single = dailyPrice != null ? dailyPrice : 0.0;
            }
            if (unlimited == null) {
                unlimited = dailyPrice != null ? dailyPrice : single;
            }
        }
        return new PriceSnapshot(packageName, single, unlimited);
    }

    private GymPackagePrice latestPrice(Long gymId, Long packageId) {
        if (gymId == null || packageId == null) {
            return null;
        }
        return packagePriceRepository
                .findFirstByGymIdAndPackageIdAndEffectiveFromLessThanEqualOrderByEffectiveFromDesc(
                        gymId, packageId, LocalDate.now(BAKU))
                .orElse(null);
    }

    private boolean isPackageAllowed(GymTimeSlotRule rule, PackageContext context) {
        if (!hasExplicitPackages(rule)) {
            return true;
        }
        if (context == null) {
            return false;
        }
        int rank = context.rank();
        for (Long allowedPackageId : rule.getAllowedPackageIds()) {
            if (context.eligiblePackageIds().contains(allowedPackageId)) {
                return true;
            }
            if (allowedPackageId != null) {
                int allowedRank = az.fitnest.catalog.util.MembershipTier.rankOf(packageContext(allowedPackageId).name());
                // Fail closed when either package name is unknown (rank 0).
                if (allowedRank > 0 && rank > 0 && allowedRank <= rank) {
                    return true;
                }
            }
        }
        return false;
    }

    private boolean hasExplicitPackages(GymTimeSlotRule rule) {
        return rule.getAllowedPackageIds() != null && !rule.getAllowedPackageIds().isEmpty();
    }

    private boolean matchesWeekday(GymTimeSlotRule rule, DayOfWeek day) {
        String weekdays = rule.getWeekdays();
        if (weekdays == null || weekdays.isBlank()) {
            return true;
        }
        for (String part : weekdays.split(",")) {
            if (part.trim().equalsIgnoreCase(day.name())) {
                return true;
            }
        }
        return false;
    }

    boolean matchesTime(GymTimeSlotRule rule, LocalTime now) {
        // R14/T-12: rules are stored with minute precision (e.g. 00:01-16:59), so a scan at
        // 16:59:59 belongs to the 16:59 minute and must not be rejected by the seconds part.
        LocalTime minute = now.truncatedTo(ChronoUnit.MINUTES);
        LocalTime start = rule.getStartTime();
        LocalTime end = rule.getEndTime();
        if (start == null && end == null) {
            return true;
        }
        if (start == null) {
            return !minute.isAfter(end);
        }
        if (end == null) {
            return !minute.isBefore(start);
        }
        if (!start.isAfter(end)) {
            return !minute.isBefore(start) && !minute.isAfter(end);
        }
        return !minute.isBefore(start) || !minute.isAfter(end);
    }

    private boolean isAllDay(GymTimeSlotRule rule) {
        return rule.getStartTime() == null && rule.getEndTime() == null;
    }

    private boolean coversEveryDay(GymTimeSlotRule rule) {
        String weekdays = rule.getWeekdays();
        if (weekdays == null || weekdays.isBlank()) {
            return true;
        }
        Set<String> days = new java.util.HashSet<>();
        for (String part : weekdays.split(",")) {
            days.add(part.trim().toUpperCase(Locale.ROOT));
        }
        return days.containsAll(ALL_DAYS);
    }

    private String formatWindow(GymTimeSlotRule rule) {
        if (rule.getStartTime() == null || rule.getEndTime() == null) {
            return null;
        }
        return rule.getStartTime().format(TIME_FORMAT) + "-" + rule.getEndTime().format(TIME_FORMAT);
    }

}
