package az.fitnest.catalog.dto.v5;

import az.fitnest.catalog.dto.response.GymEntranceScanResponse;
import com.fasterxml.jackson.annotation.JsonInclude;

public record GymEntranceScanResponseV5(
        GymEntranceScanResponse result,
        Long categoryId,
        String categoryName,
        Double entryPrice,
        /** How long to offer "change zone" after this entry; absent when it cannot be changed. */
        @JsonInclude(JsonInclude.Include.NON_NULL) Integer categoryChangeSeconds,
        /** Set on every refusal, so the app can show one universal error sheet. */
        @JsonInclude(JsonInclude.Include.NON_NULL) EntryError error) {

    public record EntryError(String code, String reason) {
        public static EntryError rejected(String reason) {
            return new EntryError("ENTRY_REJECTED", reason);
        }
    }

    /** Refusal raised before the scan produced a result. */
    public static GymEntranceScanResponseV5 rejected(String reason) {
        return new GymEntranceScanResponseV5(null, null, null, null, null, EntryError.rejected(reason));
    }
}
