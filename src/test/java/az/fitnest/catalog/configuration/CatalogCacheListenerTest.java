package az.fitnest.catalog.configuration;

import az.fitnest.catalog.landing.LandingCache;
import az.fitnest.catalog.model.entity.Gym;
import az.fitnest.catalog.model.entity.GymEntranceHistory;
import az.fitnest.catalog.model.entity.StoreDiscount;
import az.fitnest.catalog.model.entity.Translation;
import org.hibernate.event.spi.PostUpdateEvent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.cache.concurrent.ConcurrentMapCacheManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionSynchronizationUtils;

import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class CatalogCacheListenerTest {

    private final ConcurrentMapCacheManager caches = new ConcurrentMapCacheManager();
    private final AtomicReference<String> value = new AtomicReference<>("old");
    private final LandingCache landingCache = new LandingCache();
    private final CatalogCacheListener listener = new CatalogCacheListener(null, caches, landingCache);

    @BeforeEach
    void fillCachesAndOpenTransaction() {
        landingCache.register("catalog", value::get);
        CatalogCacheListener.GYM_CACHES.forEach(name -> caches.getCache(name).put("key", "old"));
        CatalogCacheListener.STORE_CACHES.forEach(name -> caches.getCache(name).put("key", "old"));
        TransactionSynchronizationManager.initSynchronization();
    }

    @AfterEach
    void closeTransaction() {
        TransactionSynchronizationManager.clear();
    }

    @Test
    void aStoreChangeClearsStoreCachesOnlyAfterCommit() {
        save(new StoreDiscount(1L, 5));
        save(new StoreDiscount(2L, 10));
        assertCached(true, true);
        assertEquals(1, TransactionSynchronizationManager.getSynchronizations().size(), "clears once per save");

        TransactionSynchronizationUtils.triggerAfterCommit();
        assertCached(true, false);
    }

    @Test
    void aGymChangeClearsGymCaches() {
        save(new Gym());
        TransactionSynchronizationUtils.triggerAfterCommit();
        assertCached(false, true);
    }

    @Test
    void aTranslationClearsBoth() {
        save(new Translation());
        TransactionSynchronizationUtils.triggerAfterCommit();
        assertCached(false, false);
    }

    @Test
    void aVisitClearsNothing() {
        save(new GymEntranceHistory());
        TransactionSynchronizationUtils.triggerAfterCommit();
        assertCached(true, true);
    }

    @Test
    void theWebsiteGetsFreshDataAfterAGymOrStoreChange() {
        landingCache.refreshStale();
        value.set("new");
        save(new GymEntranceHistory());
        TransactionSynchronizationUtils.triggerAfterCommit();
        landingCache.refreshStale();
        assertEquals("old", landingCache.get("catalog"));

        save(new StoreDiscount(1L, 5));
        landingCache.refreshStale();
        assertEquals("old", landingCache.get("catalog"), "not before the commit");
        TransactionSynchronizationUtils.triggerAfterCommit();
        landingCache.refreshStale();
        assertEquals("new", landingCache.get("catalog"));
    }

    private void save(Object entity) {
        PostUpdateEvent event = mock(PostUpdateEvent.class);
        when(event.getEntity()).thenReturn(entity);
        listener.onPostUpdate(event);
    }

    private void assertCached(boolean gyms, boolean stores) {
        assertEquals(gyms, caches.getCache("gym-listings").get("key") != null, "gym caches");
        assertEquals(stores, caches.getCache("admin-stores").get("key") != null, "store caches");
    }
}
