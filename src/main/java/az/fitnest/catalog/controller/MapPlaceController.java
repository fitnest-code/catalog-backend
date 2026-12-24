package az.fitnest.catalog.controller;

import az.fitnest.catalog.dto.response.MapPlacesResponse;
import az.fitnest.catalog.service.MapPlaceService;
import az.fitnest.catalog.util.UserContext;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
@Tag(name = "Map", description = "Mobil tətbiqin xəritəsi")
public class MapPlaceController {
    private final MapPlaceService mapPlaceService;

    @GetMapping("/api/v1/gyms/map")
    @Operation(summary = "Xəritə: bütün aktiv zallar və mağazalar",
            description = "Hamısı bir cavabda gəlir: filtr, axtarış və məsafə tətbiqdə hesablanır.")
    @SecurityRequirement(name = "bearerAuth")
    @PreAuthorize("isAuthenticated()")
    public MapPlacesResponse places(@AuthenticationPrincipal Object principal) {
        return mapPlaceService.places(UserContext.extractUserId(principal));
    }
}
