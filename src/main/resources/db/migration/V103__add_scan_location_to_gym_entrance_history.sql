ALTER TABLE gym_entrance_history
    ADD COLUMN IF NOT EXISTS user_latitude DOUBLE PRECISION,
    ADD COLUMN IF NOT EXISTS user_longitude DOUBLE PRECISION,
    ADD COLUMN IF NOT EXISTS distance_meters DOUBLE PRECISION;

COMMENT ON COLUMN gym_entrance_history.user_latitude IS 'User latitude reported at QR scan time';
COMMENT ON COLUMN gym_entrance_history.user_longitude IS 'User longitude reported at QR scan time';
COMMENT ON COLUMN gym_entrance_history.distance_meters IS 'Haversine distance in meters between user and gym at scan time';
