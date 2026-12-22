package az.fitnest.catalog.service.impl;

import az.fitnest.catalog.repository.*;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;

@Slf4j
@RequiredArgsConstructor
@Service
public class UserEventListener {

    private final SavedGymRepository savedGymRepository;
    private final SavedStoreRepository savedStoreRepository;
    private final ReservationRepository reservationRepository;
    private final ReservationAuditLogRepository reservationAuditLogRepository;
    private final GymEntranceHistoryRepository gymEntranceHistoryRepository;
    private final ReviewRepository reviewRepository;
    private final GymAdminRepository gymAdminRepository;
    private final org.springframework.cache.CacheManager cacheManager;

    /** Identity events after which the cached user (name, language) is out of date. */
    private static final java.util.Set<String> USER_CHANGED = java.util.Set.of("USER_UPDATED", "ACCOUNT_DEACTIVATED", "USER_HARD_DELETED");

    @Transactional
    @KafkaListener(topics = {"user-events"}, groupId = "catalog-backend")
    public void handleUserEvent(Map<String, Object> event) {
        String eventType = (String) event.get("eventType");
        Long userId = event.get("userId") == null ? null : parseUserId(event.get("userId"));
        if ("USER_HARD_DELETED".equals(eventType)) {
            if (userId != null) {
                log.warn("Received USER_HARD_DELETED event. Purging all data for userId: {}", userId);

                try {
                    savedGymRepository.deleteByUserId(userId);
                    savedStoreRepository.deleteByUserId(userId);
                    reservationAuditLogRepository.deleteByUserId(userId);
                    reservationRepository.deleteByUserId(userId);
                    gymEntranceHistoryRepository.deleteByUserId(userId);
                    reviewRepository.deleteByUserId(userId);
                    gymAdminRepository.deleteByUserId(userId);
                    log.info("Successfully purged all catalog data for userId: {}", userId);
                } catch (Exception e) {
                    log.error("Failed to purge catalog data for userId: {}", userId, e);
                }
            }
        }
        // After the purge, and best-effort: a cache outage must not skip erasing the user's data.
        if (userId != null && USER_CHANGED.contains(eventType)) {
            try {
                // UserServiceGrpcClient#getUserById caches under "users"; its language picks the gym texts.
                java.util.Optional.ofNullable(cacheManager.getCache("users")).ifPresent(cache -> cache.evict(userId));
            } catch (RuntimeException e) {
                log.warn("Could not evict cached user {}: {}", userId, e.getMessage());
            }
        }
    }

    private Long parseUserId(Object obj) {
        if (obj instanceof Number) {
            return ((Number) obj).longValue();
        } else if (obj instanceof String) {
            try {
                return Long.parseLong((String) obj);
            } catch (NumberFormatException e) {
                return null;
            }
        }
        return null;
    }
}
