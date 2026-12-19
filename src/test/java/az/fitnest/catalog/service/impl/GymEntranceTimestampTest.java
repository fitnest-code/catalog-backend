package az.fitnest.catalog.service.impl;

import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class GymEntranceTimestampTest {

    @Test
    void nativeScanDateIsReadAsLocalDateTimeOrTimestamp() {
        LocalDateTime at = LocalDateTime.of(2026, 12, 19, 9, 12);
        assertEquals(at, GymEntranceServiceImpl.toLocalDateTime(at));
        assertEquals(at, GymEntranceServiceImpl.toLocalDateTime(java.sql.Timestamp.valueOf(at)));
        assertNull(GymEntranceServiceImpl.toLocalDateTime(null));
    }
}
