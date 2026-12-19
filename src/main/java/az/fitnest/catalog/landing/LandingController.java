package az.fitnest.catalog.landing;

import az.fitnest.catalog.landing.dto.LandingFilters;
import az.fitnest.catalog.landing.dto.LandingGymCard;
import az.fitnest.catalog.landing.dto.LandingGymDetail;
import az.fitnest.catalog.landing.dto.LandingLogos;
import az.fitnest.catalog.landing.dto.LandingPage;
import az.fitnest.catalog.landing.dto.LandingPlaces;
import az.fitnest.catalog.landing.dto.LandingStats;
import az.fitnest.catalog.landing.dto.LandingStoreCard;
import az.fitnest.catalog.service.FileStorageService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.time.Duration;

/** Public data for the website: no login, no personal data, only gyms and stores that are switched on. */
@Slf4j
@RestController
@RequestMapping("/landing/v1")
@RequiredArgsConstructor
@Tag(name = "Landing v1", description = "Public gyms, stores and pictures for the website. lang = az | en | ru.")
class LandingController {

    private static final CacheControl ONE_MINUTE =
            CacheControl.maxAge(Duration.ofMinutes(1)).cachePublic().staleWhileRevalidate(Duration.ofMinutes(1));

    private final LandingCatalogService catalog;
    private final FileStorageService files;

    @GetMapping("/stats")
    @Operation(summary = "Numbers for the home page")
    ResponseEntity<LandingStats> stats() {
        return cached(catalog.stats());
    }

    @GetMapping("/gyms")
    @Operation(summary = "Gyms, newest first", description = "pageSize up to 500. A page past the end gives the last one.")
    ResponseEntity<LandingPage<LandingGymCard>> gyms(
            LandingQuery query,
            @RequestParam(defaultValue = "az") String lang,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "12") int pageSize) {
        return cached(catalog.gyms(LandingLanguage.from(lang), query, page, pageSize));
    }

    @GetMapping("/gyms/places")
    @Operation(summary = "Map pins of all gyms that match the same filters")
    ResponseEntity<LandingPlaces> gymPlaces(LandingQuery query, @RequestParam(defaultValue = "az") String lang) {
        return cached(catalog.gymPlaces(LandingLanguage.from(lang), query));
    }

    @GetMapping("/gyms/filters")
    @Operation(summary = "Cities, districts, categories and memberships to filter by")
    ResponseEntity<LandingFilters> gymFilters(@RequestParam(defaultValue = "az") String lang) {
        return cached(catalog.gymFilters(LandingLanguage.from(lang)));
    }

    @GetMapping("/gyms/logos")
    @Operation(summary = "One logo per gym brand, best rated first")
    ResponseEntity<LandingLogos> logos(@RequestParam(defaultValue = "48") int limit) {
        return cached(catalog.logos(limit));
    }

    @GetMapping("/gyms/{gymId:[1-9][0-9]{0,17}}")
    @Operation(summary = "One gym", description = "404 for a gym that is switched off or does not exist.")
    ResponseEntity<LandingGymDetail> gym(@PathVariable long gymId, @RequestParam(defaultValue = "az") String lang) {
        return cached(catalog.gym(LandingLanguage.from(lang), gymId));
    }

    @GetMapping("/stores")
    @Operation(summary = "Stores with a discount, newest first")
    ResponseEntity<LandingPage<LandingStoreCard>> stores(
            LandingQuery query,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "12") int pageSize) {
        return cached(catalog.stores(query, page, pageSize));
    }

    @GetMapping("/stores/places")
    @Operation(summary = "Map pins of all stores that match the same filters")
    ResponseEntity<LandingPlaces> storePlaces(LandingQuery query) {
        return cached(catalog.storePlaces(query));
    }

    @GetMapping("/stores/filters")
    @Operation(summary = "Cities, districts, categories and memberships to filter by")
    ResponseEntity<LandingFilters> storeFilters() {
        return cached(catalog.storeFilters());
    }

    @GetMapping("/stores/{storeId:[1-9][0-9]{0,17}}")
    @Operation(summary = "One store", description = "404 for a store that is switched off or does not exist.")
    ResponseEntity<LandingStoreCard> store(@PathVariable long storeId) {
        return cached(catalog.store(storeId));
    }

    @GetMapping("/media/{fileId:[1-9][0-9]{0,18}}")
    @Operation(summary = "A picture that one of the answers above shows", description = "404 for every other file.")
    void media(@PathVariable String fileId, HttpServletResponse response) {
        LandingImageOutput output = new LandingImageOutput(response);
        if (catalog.isPublicMedia(fileId)) {
            try {
                files.streamFileToOutput(fileId, output);
            } catch (RuntimeException e) {
                if (output.isStarted()) {
                    // Half a picture is already sent: breaking the connection keeps it out of caches.
                    throw e;
                }
                log.warn("Landing picture {} could not be read", fileId, e);
            }
        }
        if (!output.isStarted()) {
            response.setStatus(HttpServletResponse.SC_NOT_FOUND);
        }
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    ResponseEntity<Void> wrongNumber() {
        return ResponseEntity.badRequest().build();
    }

    private static <T> ResponseEntity<T> cached(T body) {
        return ResponseEntity.ok().cacheControl(ONE_MINUTE).body(body);
    }
}
