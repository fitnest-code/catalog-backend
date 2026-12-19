-- Gyms that were active before the one-time "new gym" push existed must not be announced as new when toggled off/on.
-- Replaces the ExistingActiveGymPushMarker startup job. Idempotent: the marker row makes the stamp run once, and on
-- databases where that job already ran the marker exists, so this is a no-op.
ALTER TABLE gyms ADD COLUMN IF NOT EXISTS new_gym_push_sent_at TIMESTAMP;

CREATE TABLE IF NOT EXISTS catalog_one_time_markers (
    marker VARCHAR(128) PRIMARY KEY
);

WITH first_run AS (
    INSERT INTO catalog_one_time_markers (marker) VALUES ('new_gym_push_existing_active')
    ON CONFLICT (marker) DO NOTHING
    RETURNING marker
)
UPDATE gyms
SET new_gym_push_sent_at = COALESCE(created_date, CURRENT_TIMESTAMP)
WHERE status = 'ACTIVE'
  AND new_gym_push_sent_at IS NULL
  AND EXISTS (SELECT 1 FROM first_run);
