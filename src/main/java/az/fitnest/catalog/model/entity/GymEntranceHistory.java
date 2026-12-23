package az.fitnest.catalog.model.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.*;

import java.time.LocalDateTime;

@Entity
@Table(name = "gym_entrance_history", indexes =
        @jakarta.persistence.Index(name = "idx_gym_entrance_history_scan_date", columnList = "scan_date"))
@Data
@EqualsAndHashCode(callSuper = true)
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class GymEntranceHistory extends BaseAuditableEntity {

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "gym_id", nullable = false)
    private Long gymId;

    @Column(name = "scan_date", nullable = false)
    private LocalDateTime scanDate;

    @Column(name = "status")
    private String status;

    @Column(name = "reason")
    private String reason;

    @Column(name = "platform")
    private String platform;

    @Column(name = "amount")
    private Double amount;

    /** How the gym is paid: SINGLE, HOME (primary gym, per entry) or MONTHLY (primary gym, 13+ entries); null = old row. */
    @Column(name = "payment_type", length = 16)
    private String paymentType;

    @Column(name = "package_id")
    private Long packageId;

    /** Selected main/sub category at QR scan time; null = legacy scans before category picker. */
    @Column(name = "category_id")
    private Long categoryId;

    /** User-reported coordinates at scan time (for geofence audit/debug). */
    @Column(name = "user_latitude")
    private Double userLatitude;

    @Column(name = "user_longitude")
    private Double userLongitude;

    /** Haversine distance in meters between user and gym coordinates at scan time. */
    @Column(name = "distance_meters")
    private Double distanceMeters;
}
