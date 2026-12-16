package az.fitnest.catalog.configuration;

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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class CatalogCacheListenerTest {

    private final ConcurrentMapCacheManager caches = new ConcurrentMapCacheManager();
    private final CatalogCacheListener listener = new CatalogCacheListener(null, caches);

    @BeforeEach
    void fillCachesAndOpenTransaction() {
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

    private void save(Object entity) {
        PostUpdateEvent event = mock(PostUpdateEvent.class);
        when(event.getEntity()).thenReturn(entity);
        listener.onPostUpdate(event);
    }

    private void assertCached(boolean gyms, boolean stores) {
        assertEquals(gyms, caches.getCache("landing-gyms-v2").get("key") != null, "gym caches");
        assertEquals(stores, caches.getCache("landing-store-filters").get("key") != null, "store caches");
    }
}
