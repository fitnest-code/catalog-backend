package az.fitnest.catalog.controller;

import az.fitnest.catalog.dto.v5.GymDetailResponseV5;
import az.fitnest.catalog.dto.v5.GymEntranceCategoryRequestV5;
import az.fitnest.catalog.dto.v5.GymEntranceEligibilityRequestV5;
import az.fitnest.catalog.dto.v5.GymEntranceEligibilityResponseV5;
import az.fitnest.catalog.dto.v5.GymEntranceScanRequestV5;
import az.fitnest.catalog.dto.v5.GymEntranceScanResponseV5;
import az.fitnest.catalog.exception.BaseException;
import az.fitnest.catalog.service.GymDetailV5Service;
import az.fitnest.catalog.service.GymEntranceV4Service;
import az.fitnest.catalog.service.GymEntranceV5Service;
import az.fitnest.catalog.util.UserContext;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.function.Supplier;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * v5 gym endpoints: category-aware (main + sub) detail and QR entrance. Parallel to v1/v4 on purpose so
 * those response contracts stay frozen for released mobile builds.
 */
@RestController
@RequestMapping("/api/v5/gyms")
@RequiredArgsConstructor
@Slf4j
@Tag(name = "Gyms V5", description = "Kateqoriya (əsas + alt) dəstəkli zal təfərrüatı və giriş")
@SecurityRequirement(name = "bearerAuth")
public class GymV5Controller {

    private final GymDetailV5Service detailService;
    private final GymEntranceV5Service entranceService;
    private final GymEntranceV4Service primaryEntranceService;

    @GetMapping("/{gymId:\\d+}")
    @Operation(summary = "Gym detail v5 (v4 detail + category offerings)")
    public ResponseEntity<GymDetailResponseV5> getGymDetail(
            @AuthenticationPrincipal Object principal, @PathVariable Long gymId) {
        return ResponseEntity.ok(detailService.getGymDetail(UserContext.extractUserId(principal), gymId));
    }

    @PostMapping("/entrance/eligibility")
    @Operation(summary = "Entrance eligibility v5 (adds category chips)",
            description = "Optional body {gymId | qrCodeValue} yields the category picker chips for that gym.")
    public ResponseEntity<GymEntranceEligibilityResponseV5> eligibility(
            @AuthenticationPrincipal Object principal,
            @RequestBody(required = false) GymEntranceEligibilityRequestV5 request) {
        return ResponseEntity.ok(entranceService.checkEligibility(principal, request));
    }

    @PostMapping("/entrance/scan")
    @Operation(summary = "QR entrance scan v5 (category-aware)")
    public ResponseEntity<GymEntranceScanResponseV5> scan(
            @AuthenticationPrincipal Object principal,
            @Valid @RequestBody GymEntranceScanRequestV5 request,
            @RequestHeader(value = "User-Agent", required = false) String userAgent) {
        return guarded(() -> entranceService.scan(principal, request, userAgent));
    }

    @PatchMapping("/entrance/{visitId:\\d+}/category")
    @Operation(summary = "Correct the zone right after an entry (once)",
            description = "visitId = result.visitId of the scan. Allowed only when the scan returned categoryChangeSeconds.")
    public ResponseEntity<GymEntranceScanResponseV5> changeCategory(
            @AuthenticationPrincipal Object principal, @PathVariable Long visitId,
            @Valid @RequestBody GymEntranceCategoryRequestV5 request) {
        return guarded(() -> entranceService.changeCategory(principal, visitId, request.categoryId()));
    }

    /** Every refusal, whatever raised it, reaches the app as ENTRY_REJECTED + reason. */
    private static ResponseEntity<GymEntranceScanResponseV5> guarded(Supplier<GymEntranceScanResponseV5> call) {
        try {
            var response = call.get();
            return ResponseEntity.status(statusFor(response)).body(response);
        } catch (ResponseStatusException e) {
            return rejected(e.getStatusCode().value(), e.getReason());
        } catch (BaseException e) {
            return rejected(e.getHttpStatus().value(), e.getErrorCode());
        } catch (IllegalArgumentException e) {
            return "error.invalid_qr_code".equals(e.getMessage())
                    ? rejected(400, "INVALID_QR_CODE") : rejected(401, "UNAUTHORIZED");
        } catch (Exception e) {
            log.error("QR entrance v5 failed", e);
            return rejected(500, "TECHNICAL_ERROR");
        }
    }

    /** Mirrors v4 primary-gym scan; categoryId is mandatory when the gym has subs / several categories. */
    @PostMapping("/entrance/primary-scan")
    @Operation(summary = "Primary Gym check-in v5 (adds optional categoryId)")
    public Object primaryScan(@Valid @RequestBody GymEntranceV4Service.Scan input) {
        return primaryEntranceService.scan(input, true);
    }

    private static ResponseEntity<GymEntranceScanResponseV5> rejected(int status, String reason) {
        return ResponseEntity.status(status).body(GymEntranceScanResponseV5.rejected(reason));
    }

    // Same decision -> HTTP status mapping as the classic v1 scan endpoint in GymController.
    private static int statusFor(GymEntranceScanResponseV5 response) {
        var result = response.result();
        String decision = result == null ? null : result.decision();
        if ("CONFIRMATION_REQUIRED".equals(decision) || "HOME_GYM_CONFIRMATION_REQUIRED".equals(decision)
                || "QR_SCAN_CONFLICT".equals(decision)) return 409;
        if ("INVALID_QR_SCAN_ID".equals(decision)) return 400;
        if ("OTHER_GYMS_LOCKED".equals(decision)
                || "VISIT_LIMIT_EXCEEDED".equals(decision)
                || "DAILY_LIMIT_REACHED".equals(decision)
                || "HOME_MONTHLY_LIMIT_REACHED".equals(decision)
                || "TIER_NOT_ALLOWED_AT_THIS_TIME".equals(decision)
                || "SUBSCRIPTION_FROZEN".equals(decision)) return 403;
        return 200;
    }
}
