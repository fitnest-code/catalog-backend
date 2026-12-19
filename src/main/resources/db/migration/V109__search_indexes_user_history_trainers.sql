-- Admin QR history (per user, newest first) and trainer lists (per gym) were seq-scanning.
CREATE INDEX IF NOT EXISTS idx_gym_entrance_history_user_scan ON gym_entrance_history (user_id, scan_date DESC);
CREATE INDEX IF NOT EXISTS idx_trainers_gym_id ON trainers (gym_id);
