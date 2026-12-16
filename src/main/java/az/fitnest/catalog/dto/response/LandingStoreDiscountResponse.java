package az.fitnest.catalog.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "A store discount and the subscription package it is for.")
public record LandingStoreDiscountResponse(Long packageId, Integer percent) {
}
