package az.fitnest.catalog.util;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class AzerbaijanLocationsTest {

    @Test
    void everyRayonSurvivesCanonicalization() {
        for (String rayon : AzerbaijanLocations.BAKI_RAYONS) {
            assertEquals(rayon, AzerbaijanLocations.canonicalRayon(rayon));
            assertEquals(rayon, AzerbaijanLocations.canonicalRayon(rayon + " r."));
        }
    }

    @Test
    void townsNearTheCapitalAreCities() {
        assertEquals("Xırdalan", AzerbaijanLocations.canonical("Khirdalan"));
        assertEquals("Masazır", AzerbaijanLocations.canonical("Masazir"));
    }
}
