package az.fitnest.catalog.util;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class CityAndRayonTest {

    @ParameterizedTest
    @CsvSource({
            "Xətai rayonu,      ,        Bakı,     Xətai",
            "Səbail rayonu,     ,        Bakı,     Səbail",
            "Xətai rayonu,      Nəsimi,  Bakı,     Nəsimi",
            "Bakı,              Yasamal, Bakı,     Yasamal",
            "Bakı,              ,        Bakı,     ",
            "Sumqayıt,          Xətai,   Sumqayıt, ",
            "Abşeron rayonu,    ,        Abşeron,  ",
            ",                  ,        ,         ",
    })
    void districtOfTheCapitalIsNeverACity(String city, String rayon, String wantedCity, String wantedRayon) {
        assertArrayEquals(new String[]{wantedCity, wantedRayon},
                AzerbaijanLocations.normalizeCityAndRayon(city, rayon));
    }
}
