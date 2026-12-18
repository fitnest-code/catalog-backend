package az.fitnest.catalog.service;

import az.fitnest.catalog.client.OrderServiceGrpcClient;
import az.fitnest.catalog.util.MembershipTier;
import az.fitnest.order.grpc.PackageNameInfo;
import az.fitnest.order.grpc.SubscriptionPackageInfo;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import java.time.Duration;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * The one place catalog reads subscription package data (names, plans, tier rank) from order-backend.
 * Successful answers are cached and bounded; a failed gRPC call is never cached. The plan list is served
 * stale when order-backend is down, so a restart-free outage does not turn every gym into "unknown tier".
 */
@Slf4j
@Component
public class PackageDirectory {

    private static final long PLANS_TTL_MILLIS = Duration.ofMinutes(5).toMillis();

    private final OrderServiceGrpcClient order;
    private final Cache<Long, PackageNameInfo> names = Caffeine.newBuilder()
            .maximumSize(10_000)
            .expireAfterWrite(Duration.ofHours(2))
            .build();

    private volatile List<SubscriptionPackageInfo> plans;
    private volatile long plansLoadedAt;

    public PackageDirectory(OrderServiceGrpcClient order) {
        this.order = order;
    }

    /** All gym plans. Throws only when order-backend fails and nothing was ever loaded. */
    public List<SubscriptionPackageInfo> gymPlans() {
        List<SubscriptionPackageInfo> current = plans;
        if (current != null && System.currentTimeMillis() - plansLoadedAt < PLANS_TTL_MILLIS) {
            return current;
        }
        try {
            List<SubscriptionPackageInfo> fresh = List.copyOf(order.getGymPlans());
            plans = fresh;
            plansLoadedAt = System.currentTimeMillis();
            return fresh;
        } catch (RuntimeException e) {
            if (current == null) {
                throw e;
            }
            log.warn("Order service did not answer, keeping the gym plans it knew: {}", e.toString());
            return current;
        }
    }

    /** Package infos by id; ids order-backend does not know are absent. Throws when order-backend fails. */
    public Map<Long, PackageNameInfo> infosByIds(Collection<Long> ids) {
        Map<Long, PackageNameInfo> result = new LinkedHashMap<>();
        List<Long> missing = new java.util.ArrayList<>();
        for (Long id : ids) {
            if (id == null || result.containsKey(id)) continue;
            PackageNameInfo hit = names.getIfPresent(id);
            if (hit != null) {
                result.put(id, hit);
            } else if (!missing.contains(id)) {
                missing.add(id);
            }
        }
        if (!missing.isEmpty()) {
            for (PackageNameInfo info : order.getPackageNamesByIds(missing)) {
                names.put(info.getPackageId(), info);
                result.put(info.getPackageId(), info);
            }
        }
        return result;
    }

    /** Same as {@link #infosByIds} but an order-backend failure yields only what is already cached. */
    public Map<Long, PackageNameInfo> knownInfosByIds(Collection<Long> ids) {
        try {
            return infosByIds(ids);
        } catch (RuntimeException e) {
            log.warn("Could not resolve package names {}: {}", ids, e.toString());
            Map<Long, PackageNameInfo> cached = new LinkedHashMap<>();
            for (Long id : ids) {
                PackageNameInfo hit = id == null ? null : names.getIfPresent(id);
                if (hit != null) cached.put(id, hit);
            }
            return cached;
        }
    }

    /** Plan name by id (plan list first, then the name lookup); null when unknown. Throws on order-backend failure. */
    public String nameOf(Long packageId) {
        if (packageId == null) return null;
        for (SubscriptionPackageInfo plan : gymPlans()) {
            if (plan.getPackageId() == packageId) return plan.getName();
        }
        PackageNameInfo info = infosByIds(List.of(packageId)).get(packageId);
        return info == null ? null : info.getName();
    }

    /** Tier rank (1 bronze .. 4 platinum) of a package, 0 when its name is not a known tier. */
    public int rankOf(Long packageId) {
        return MembershipTier.rankOf(nameOf(packageId));
    }

    /**
     * Whether a member on {@code userPackageId} may use a gym offering {@code gymPackageIds}: some offered tier is
     * at or below the member's tier. On any order-backend failure it falls back to an exact id match.
     */
    public boolean isPackageSufficient(Long userPackageId, List<Long> gymPackageIds) {
        if (userPackageId == null || gymPackageIds == null || gymPackageIds.isEmpty()) {
            return false;
        }
        try {
            int userRank = rankOf(userPackageId);
            for (Long gymPackageId : gymPackageIds) {
                int gymRank = rankOf(gymPackageId);
                if (gymRank > 0 && gymRank <= userRank) {
                    return true;
                }
            }
        } catch (RuntimeException e) {
            log.error("Package rank check failed, falling back to exact match: {}", e.getMessage(), e);
        }
        return gymPackageIds.contains(userPackageId);
    }
}
