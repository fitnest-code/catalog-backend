package az.fitnest.catalog.dto.response;
import az.fitnest.catalog.dto.request.*;
import az.fitnest.catalog.dto.*;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;

@Builder
@Schema(description = "İstifadəçinin QR skan tarixçəsi (Admin üçün)")
public record AdminQrScanHistoryResponse(
    @Schema(description = "Tarix və saat", example = "25.10.2023 14:30")
    String dateTime,

    @Schema(description = "İdman zalının adı", example = "Fitnest Academy")
    String gymName,

    @Schema(description = "Skan statusu", example = "ELIGIBLE")
    String status,

    @Schema(description = "Uğursuzluq səbəbi (əgər varsa)", example = "TOO_FAR_FROM_GYM")
    String failedReason,

    @Schema(description = "Platforma", example = "iOS")
    String platform,

    @Schema(description = "Skan zamanı istifadəçi enliyi")
    Double userLatitude,

    @Schema(description = "Skan zamanı istifadəçi uzunluğu")
    Double userLongitude,

    @Schema(description = "Skan zamanı istifadəçi ilə zal arasındakı məsafə (metr)")
    Double distanceMeters,

    @com.fasterxml.jackson.annotation.JsonIgnore
    java.time.LocalDateTime rawDate
) {}
