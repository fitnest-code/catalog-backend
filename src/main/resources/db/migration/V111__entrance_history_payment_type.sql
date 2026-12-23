-- How the gym is paid for an entry: SINGLE, HOME (primary gym, still per entry) or MONTHLY (primary gym, 13+ entries).
ALTER TABLE gym_entrance_history ADD COLUMN IF NOT EXISTS payment_type VARCHAR(16);
