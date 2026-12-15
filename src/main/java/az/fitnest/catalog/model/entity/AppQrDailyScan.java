package az.fitnest.catalog.model.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.time.LocalDate;

/** Scans of the app download QR per day; {@link AppQrCode} only keeps the all-time total. */
@Entity
@Table(name = "app_qr_daily_scans")
@IdClass(AppQrDailyScan.Key.class)
@Getter
@NoArgsConstructor
public class AppQrDailyScan {

    @Id
    @Column(name = "day", nullable = false)
    private LocalDate day;

    @Id
    @Column(name = "mode", nullable = false, length = 16)
    private String mode;

    @Column(name = "scan_count", nullable = false)
    private long scanCount;

    public record Key(LocalDate day, String mode) implements Serializable {}
}
