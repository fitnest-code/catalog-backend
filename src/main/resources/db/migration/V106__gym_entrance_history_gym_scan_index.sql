CREATE INDEX IF NOT EXISTS idx_gym_entrance_history_gym_scan ON gym_entrance_history (gym_id, scan_date DESC);
