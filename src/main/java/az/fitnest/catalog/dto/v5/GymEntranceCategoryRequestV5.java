package az.fitnest.catalog.dto.v5;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

public record GymEntranceCategoryRequestV5(@NotNull @Positive Long categoryId) {}
