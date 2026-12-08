package az.fitnest.catalog.repository;

import az.fitnest.catalog.model.entity.Gym;
import az.fitnest.catalog.model.entity.GymImage;

import java.util.Optional;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

public interface GymImageRepository
        extends JpaRepository<GymImage, Long> {
    public List<GymImage> findByGym(Gym var1);

    public List<GymImage> findByGymId(Long var1);

    public Optional<GymImage> findFirstByGymIdAndImageName(Long gymId, String imageName);

    void deleteByGymId(Long gymId);

    /** Newest logo of each ACTIVE gym, best rated gyms first. */
    @org.springframework.data.jpa.repository.Query(value = """
            SELECT logo.gym_id AS "gymId", logo.name AS "name", logo.url AS "url"
            FROM (
                SELECT DISTINCT ON (g.id) g.id AS gym_id, g.name, g.rating, gi.url
                FROM gyms g
                JOIN gym_images gi ON gi.gym_id = g.id
                WHERE g.status = 'ACTIVE'
                  AND TRIM(gi.url) <> ''
                  AND 'logo' IN (LOWER(TRIM(gi.type)), LOWER(TRIM(gi.image_name)), LOWER(TRIM(gi.title)))
                ORDER BY g.id, gi.id DESC
            ) logo
            ORDER BY logo.rating DESC NULLS LAST, logo.gym_id
            LIMIT :limit
            """, nativeQuery = true)
    List<az.fitnest.catalog.repository.projection.GymLogoProjection> findActiveGymLogos(
            @org.springframework.data.repository.query.Param("limit") int limit);

    @org.springframework.data.jpa.repository.Query("SELECT gi.url FROM GymImage gi")
    List<String> findAllUrls();
}
