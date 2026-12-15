package az.fitnest.catalog.repository;

import az.fitnest.catalog.model.entity.AppQrDailyScan;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;

public interface AppQrDailyScanRepository extends Repository<AppQrDailyScan, AppQrDailyScan.Key> {

    /** One atomic statement: the redirect is public and can be hit in parallel. */
    @Modifying
    @Query(value = """
            INSERT INTO app_qr_daily_scans (day, mode, scan_count) VALUES (:day, :mode, 1)
            ON CONFLICT (day, mode) DO UPDATE SET scan_count = app_qr_daily_scans.scan_count + 1
            """, nativeQuery = true)
    void increment(@Param("day") LocalDate day, @Param("mode") String mode);

    @Query("SELECT s.day, s.scanCount FROM AppQrDailyScan s WHERE s.mode = :mode AND s.day BETWEEN :from AND :to")
    List<Object[]> findByDay(@Param("mode") String mode, @Param("from") LocalDate from, @Param("to") LocalDate to);

    @Query("SELECT MIN(s.day) FROM AppQrDailyScan s")
    LocalDate findFirstDay();
}
