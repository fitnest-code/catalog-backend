package az.fitnest.catalog.landing;

import az.fitnest.catalog.landing.dto.LandingWorkHours;
import az.fitnest.catalog.model.entity.Gym;
import az.fitnest.catalog.model.entity.GymWorkHour;
import az.fitnest.catalog.model.enums.GymWorkHourPeriod;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.LocalTime;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class LandingTextTest {

    @Test
    void notesAreSplitFromTheDescription() {
        assertArrayEquals(new String[]{"Böyük zal", "duş var"}, LandingText.splitNote("Böyük zal\nQeyd: duş var"));
        assertArrayEquals(new String[]{null, "duş var"}, LandingText.splitNote("Qeyd: duş var"));
        assertArrayEquals(new String[]{"Zal Qeyd yoxdur", null}, LandingText.splitNote("Zal Qeyd yoxdur"));
        assertArrayEquals(new String[]{null, null}, LandingText.splitNote(null));
        assertEquals("öz dəsmalınız", LandingText.noteOf("QEYD – öz dəsmalınız"));
        assertNull(LandingText.noteOf("Sauna"));
    }

    @Test
    void onlyRealPicturesAreServed() {
        assertEquals("image/png", type("\u0089PNG\r\n"));
        assertEquals("image/jpeg", type("ÿØÿà"));
        assertEquals("image/webp", type("RIFF1234WEBPVP8 "));
        assertEquals("image/svg+xml", type("<?xml version=\"1.0\"?><svg xmlns=\"x\">"));
        assertNull(type("RIFF1234WAVEfmt "));
        assertNull(type("<html><script>alert(1)</script><svg></svg></html>"));
        assertNull(type("%PDF-1.7"));
    }

    @Test
    void severalSlotsOfADayStartWithTheEarliest() {
        assertEquals(List.of("Cümə: 09:00 - 10:00", "Cümə: 18:00 - 19:00", "Bazar: 10:00 - 11:00"),
                LandingCatalogLoader.earliestFirst(
                        List.of("Cümə: 18:00 - 19:00", "Bazar: 10:00 - 11:00", "Cümə: 09:00 - 10:00")));
    }

    @Test
    void hoursSayWhoTheyAreFor() {
        Gym gym = new Gym();
        gym.setGeneralWorkHours(Set.of());
        gym.setWorkHoursWoman(Set.of(new GymWorkHour(GymWorkHourPeriod.MONDAY, LocalTime.of(9, 0), LocalTime.of(18, 0))));
        gym.setWorkHoursMan(Set.of());

        assertEquals(new LandingWorkHours(List.of(), List.of("Monday: 09:00 - 18:00"), List.of()),
                LandingCatalogLoader.workHoursByGender(gym, LandingLanguage.EN));
    }

    private static String type(String content) {
        byte[] bytes = content.getBytes(StandardCharsets.ISO_8859_1);
        return LandingImageOutput.imageType(bytes, 0, bytes.length);
    }
}
