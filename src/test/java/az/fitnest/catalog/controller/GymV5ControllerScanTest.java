package az.fitnest.catalog.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;

import az.fitnest.catalog.dto.response.GymEntranceScanResponse;
import az.fitnest.catalog.dto.v5.GymEntranceScanRequestV5;
import az.fitnest.catalog.dto.v5.GymEntranceScanResponseV5;
import az.fitnest.catalog.exception.ResourceNotFoundException;
import az.fitnest.catalog.repository.GymRepository;
import az.fitnest.catalog.service.GymEntranceService;
import az.fitnest.catalog.service.GymEntranceV5Service;
import az.fitnest.catalog.service.category.CategoryEntryPriceResolver;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.server.ResponseStatusException;

/** SCRUM-237: every v5 scan refusal carries ENTRY_REJECTED + reason; confirmations do not. */
class GymV5ControllerScanTest {

    private final GymEntranceService classic = mock(GymEntranceService.class);
    private final GymV5Controller controller = new GymV5Controller(null,
            new GymEntranceV5Service(classic, mock(GymRepository.class), null,
                    new CategoryEntryPriceResolver(null, null, null), null, null, null), null);

    @Test
    void homeGymConfirmationIsAConflictWithoutAnError() {
        givenResult(false, "HOME_GYM_CONFIRMATION_REQUIRED", "HOME_GYM_CONFIRMATION_REQUIRED");
        assertResponse(409, null);
    }

    @Test
    void refusalsCarryTheReason() {
        givenResult(false, "VISIT_LIMIT_EXCEEDED", "VISIT_LIMIT_EXCEEDED");
        assertResponse(403, "VISIT_LIMIT_EXCEEDED");
        givenResult(false, null, "TOO_FAR_FROM_GYM");
        assertResponse(200, "TOO_FAR_FROM_GYM");
    }

    @Test
    void entriesAndRepeatedScansHaveNoError() {
        givenResult(true, "ENTERED_STANDARD", null);
        assertResponse(200, null);
        givenResult(false, null, "ALREADY_SCANNED_TODAY");
        assertResponse(200, null);
    }

    @Test
    void exceptionsUseTheSameShape() {
        givenFailure(new ResponseStatusException(HttpStatus.BAD_REQUEST, "CATEGORY_NOT_ON_GYM"));
        assertResponse(400, "CATEGORY_NOT_ON_GYM");
        givenFailure(new ResourceNotFoundException("GYM_NOT_FOUND", "error.gym_not_found"));
        assertResponse(404, "GYM_NOT_FOUND");
        givenFailure(new IllegalArgumentException("error.invalid_qr_code"));
        assertResponse(400, "INVALID_QR_CODE");
        givenFailure(new IllegalArgumentException("error.unauthorized"));
        assertResponse(401, "UNAUTHORIZED");
        givenFailure(new RuntimeException("db down"));
        assertResponse(500, "TECHNICAL_ERROR");
    }

    private void givenResult(boolean allowed, String decision, String reason) {
        var result = GymEntranceScanResponse.builder().isAllowed(allowed).decision(decision).reason(reason).build();
        org.mockito.Mockito.doReturn(new GymEntranceService.CategoryScanOutcome(result, 7.0, 42L)).when(classic)
                .scanGymQrEntrance(any(), any(), any(), any(), any(), any(), any(), any(), any());
    }

    private void givenFailure(RuntimeException failure) {
        org.mockito.Mockito.doThrow(failure).when(classic)
                .scanGymQrEntrance(any(), any(), any(), any(), any(), any(), any(), any(), any());
    }

    private void assertResponse(int status, String reason) {
        ResponseEntity<GymEntranceScanResponseV5> response = controller.scan(
                7L, new GymEntranceScanRequestV5("253", 40.4, 49.8, null, null, null, 42L), "iOS");
        assertEquals(status, response.getStatusCode().value());
        var error = response.getBody().error();
        if (reason == null) {
            assertNull(error);
        } else {
            assertEquals("ENTRY_REJECTED", error.code());
            assertEquals(reason, error.reason());
        }
    }
}
