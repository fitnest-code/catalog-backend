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

    /**
     * One logo per brand of ACTIVE gyms, best rated first. The logo is the newest image tagged
     * "logo", otherwise the cover (where partner logos are stored). A trailing "(branch)" in the
     * name is ignored so branches of one brand are listed once.
     */
    @org.springframework.data.jpa.repository.Query(value = """
            WITH candidates AS (
                SELECT g.id, g.name, g.rating,
                       COALESCE(
                           (SELECT gi.url FROM gym_images gi
                             WHERE gi.gym_id = g.id
                               AND TRIM(gi.url) <> ''
                               AND 'logo' IN (LOWER(TRIM(gi.type)), LOWER(TRIM(gi.image_name)), LOWER(TRIM(gi.title)))
                             ORDER BY gi.id DESC
                             LIMIT 1),
                           NULLIF(TRIM(g.cover_image_url), '')) AS url
                FROM gyms g
                WHERE g.status = 'ACTIVE'
            ), brands AS (
                SELECT DISTINCT ON (LOWER(TRIM(REGEXP_REPLACE(name, '\\([^)]*\\)\\s*$', ''))))
                       id, name, rating, url
                FROM candidates
                WHERE url IS NOT NULL
                ORDER BY LOWER(TRIM(REGEXP_REPLACE(name, '\\([^)]*\\)\\s*$', ''))), rating DESC NULLS LAST, id
            )
            SELECT id AS "gymId", name AS "name", url AS "url"
            FROM brands
            ORDER BY rating DESC NULLS LAST, id
            LIMIT :limit
            """, nativeQuery = true)
    List<az.fitnest.catalog.repository.projection.GymLogoProjection> findActiveGymLogos(
            @org.springframework.data.repository.query.Param("limit") int limit);

    @org.springframework.data.jpa.repository.Query("SELECT gi.url FROM GymImage gi")
    List<String> findAllUrls();

    /** The first room photo of each gym, for list cards; gyms without a room photo are left out. */
    @org.springframework.data.jpa.repository.Query(value = """
            SELECT DISTINCT ON (r.gym_id) r.gym_id AS "gymId", i.picture_url AS "url"
            FROM gym_rooms r
            JOIN room_images i ON i.room_id = r.id
            WHERE r.gym_id IN (:gymIds)
            ORDER BY r.gym_id, r.id, i.id
            """, nativeQuery = true)
    List<az.fitnest.catalog.repository.projection.GymPhotoProjection> findFirstRoomPhotos(
            @org.springframework.data.repository.query.Param("gymIds") java.util.Collection<Long> gymIds);
}
