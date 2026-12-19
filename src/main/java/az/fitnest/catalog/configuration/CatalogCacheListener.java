package az.fitnest.catalog.configuration;

import az.fitnest.catalog.landing.LandingCache;
import az.fitnest.catalog.model.entity.AppQrCode;
import az.fitnest.catalog.model.entity.AppQrDailyScan;
import az.fitnest.catalog.model.entity.GymAdmin;
import az.fitnest.catalog.model.entity.GymEntranceHistory;
import az.fitnest.catalog.model.entity.PrimaryGymOutboxV4;
import az.fitnest.catalog.model.entity.Reservation;
import az.fitnest.catalog.model.entity.ReservationAuditLog;
import az.fitnest.catalog.model.entity.ReservationCancelReason;
import az.fitnest.catalog.model.entity.SavedGym;
import az.fitnest.catalog.model.entity.SavedStore;
import az.fitnest.catalog.model.entity.Store;
import az.fitnest.catalog.model.entity.StoreDiscount;
import az.fitnest.catalog.model.entity.StoreImage;
import az.fitnest.catalog.model.entity.TrainerReservationDate;
import az.fitnest.catalog.model.entity.Translation;
import jakarta.annotation.PostConstruct;
import jakarta.persistence.EntityManagerFactory;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.hibernate.engine.spi.SessionFactoryImplementor;
import org.hibernate.event.service.spi.EventListenerRegistry;
import org.hibernate.event.spi.EventType;
import org.hibernate.event.spi.PostDeleteEvent;
import org.hibernate.event.spi.PostDeleteEventListener;
import org.hibernate.event.spi.PostInsertEvent;
import org.hibernate.event.spi.PostInsertEventListener;
import org.hibernate.event.spi.PostUpdateEvent;
import org.hibernate.event.spi.PostUpdateEventListener;
import org.hibernate.persister.entity.EntityPersister;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.List;
import java.util.Set;

/**
 * Clears the cached gym and store answers whenever a gym, a store or anything shown with them is saved or deleted,
 * so a new write method cannot forget to. Native and bulk queries do not pass through here: those need @CacheEvict.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class CatalogCacheListener implements PostInsertEventListener, PostUpdateEventListener, PostDeleteEventListener {

    static final List<String> GYM_CACHES = List.of(
            "main-page-gyms", "gym-listings", "gym-detail", "gym-images", "home-eligible-gym-count",
            "gym-count-by-category", "gym-count-by-subscription",
            // legacy website API (LandingPublic*ServiceImpl), until landing-frontend moves to /landing/v1
            "landing-gyms", "landing-gyms-v2", "landing-gym-detail", "landing-gym-detail-v2", "landing-gym-filters",
            "landing-home-gyms", "landing-stats", "landing-media-public");

    static final List<String> STORE_CACHES = List.of(
            "admin-stores", "admin-store-details", "stores-details-base",
            "stores-locations",
            "landing-stores", "landing-store-detail", "landing-store-filters", "landing-home-stores", "landing-media-public");

    private static final Set<Class<?>> STORE_ENTITIES = Set.of(Store.class, StoreDiscount.class, StoreImage.class);

    /** Written all day by members, and not part of any cached answer. Every other entity clears the gym caches. */
    private static final Set<Class<?>> MEMBER_ACTIVITY = Set.of(
            GymEntranceHistory.class, SavedGym.class, SavedStore.class, Reservation.class, ReservationAuditLog.class,
            ReservationCancelReason.class, TrainerReservationDate.class, AppQrCode.class, AppQrDailyScan.class,
            PrimaryGymOutboxV4.class, GymAdmin.class);

    private final EntityManagerFactory entityManagerFactory;
    private final CacheManager cacheManager;
    private final LandingCache landingCache;

    // One object each: Spring keeps these in a set, so a save that writes 50 rows still clears once.
    private final TransactionSynchronization clearGyms = clearAfterCommit(GYM_CACHES);
    private final TransactionSynchronization clearStores = clearAfterCommit(STORE_CACHES);

    @PostConstruct
    void register() {
        EventListenerRegistry registry = entityManagerFactory.unwrap(SessionFactoryImplementor.class)
                .getServiceRegistry().requireService(EventListenerRegistry.class);
        registry.appendListeners(EventType.POST_INSERT, this);
        registry.appendListeners(EventType.POST_UPDATE, this);
        registry.appendListeners(EventType.POST_DELETE, this);
    }

    @Override
    public void onPostInsert(PostInsertEvent event) {
        changed(event.getEntity());
    }

    @Override
    public void onPostUpdate(PostUpdateEvent event) {
        changed(event.getEntity());
    }

    @Override
    public void onPostDelete(PostDeleteEvent event) {
        changed(event.getEntity());
    }

    @Override
    public boolean requiresPostCommitHandling(EntityPersister persister) {
        return false;
    }

    private void changed(Object entity) {
        Class<?> type = entity.getClass();
        if (MEMBER_ACTIVITY.contains(type)) {
            return;
        }
        boolean translation = type == Translation.class;
        if (translation || STORE_ENTITIES.contains(type)) {
            schedule(clearStores);
        }
        if (translation || !STORE_ENTITIES.contains(type)) {
            schedule(clearGyms);
        }
    }

    /** Only after the commit: clearing earlier lets a visitor put the old answer back. */
    private void schedule(TransactionSynchronization clear) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(clear);
        } else {
            clear.afterCommit();
        }
    }

    private TransactionSynchronization clearAfterCommit(List<String> names) {
        return new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                landingCache.clear();
                for (String name : names) {
                    try {
                        Cache cache = cacheManager.getCache(name);
                        if (cache != null) {
                            cache.clear();
                        }
                    } catch (RuntimeException e) {
                        // The save itself succeeded; the entry still expires on its own.
                        log.warn("Could not clear cache {}", name, e);
                    }
                }
            }
        };
    }
}
