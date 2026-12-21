package az.fitnest.catalog.dto.response;

import com.fasterxml.jackson.annotation.JsonFormat;

import java.time.LocalDate;

/** A review in the all-gyms admin list: the gym's review fields plus which gym it is for. */
public record AdminReviewRow(
        Long id,
        Integer rating,
        String comment,
        GymReviewAuthorResponse author,
        String status,
        @JsonFormat(pattern = "yyyy-MM-dd") LocalDate created_at,
        Long gym_id,
        String gym_name,
        /** The gym's main (cover) image: a URL or a media key. */
        String gym_image_url
) {}
