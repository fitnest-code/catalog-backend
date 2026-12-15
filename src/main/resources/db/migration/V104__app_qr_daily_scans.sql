CREATE TABLE IF NOT EXISTS app_qr_daily_scans (
    day         DATE        NOT NULL,
    mode        VARCHAR(16) NOT NULL,
    scan_count  BIGINT      NOT NULL,
    PRIMARY KEY (day, mode)
);

CREATE INDEX IF NOT EXISTS idx_gym_entrance_history_scan_date ON gym_entrance_history (scan_date);
