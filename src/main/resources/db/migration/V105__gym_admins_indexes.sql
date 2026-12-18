CREATE INDEX IF NOT EXISTS idx_gym_admins_gym_id_id ON gym_admins (gym_id, id);
CREATE INDEX IF NOT EXISTS idx_gym_admins_user_id ON gym_admins (user_id);
