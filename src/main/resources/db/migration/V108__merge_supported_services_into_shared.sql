-- One shared supported_services row per service name (case/space-insensitive).
-- Per-gym copies (gym_id set) are merged into it: links, translations and an icon move over,
-- then the copies are deleted. Names that differ ("pilates" vs "pilates studio") stay separate.
-- Keeper per name: an existing shared row first, then one with an icon, then the lowest id.

CREATE TEMP TABLE svc_map ON COMMIT DROP AS
SELECT id AS old_id,
       first_value(id) OVER (PARTITION BY lower(trim(name))
                             ORDER BY (gym_id IS NULL) DESC, (icon_url IS NOT NULL) DESC, id) AS keep_id
FROM supported_services;

CREATE TEMP TABLE svc_dup ON COMMIT DROP AS
SELECT old_id, keep_id FROM svc_map WHERE old_id <> keep_id;

-- Gym package links (gym_subscriptions -> services).
INSERT INTO gym_subscription_services (gym_subscription_id, supported_service_id)
SELECT DISTINCT l.gym_subscription_id, d.keep_id
FROM gym_subscription_services l JOIN svc_dup d ON d.old_id = l.supported_service_id
ON CONFLICT DO NOTHING;
DELETE FROM gym_subscription_services l USING svc_dup d WHERE l.supported_service_id = d.old_id;

-- Category service links (no FK, same ids).
INSERT INTO gym_category_services (gym_id, category_id, supported_service_id)
SELECT DISTINCT l.gym_id, l.category_id, d.keep_id
FROM gym_category_services l JOIN svc_dup d ON d.old_id = l.supported_service_id
ON CONFLICT DO NOTHING;
DELETE FROM gym_category_services l USING svc_dup d WHERE l.supported_service_id = d.old_id;

-- Translations: the keeper keeps its own; a language it lacks comes from the lowest-id copy.
INSERT INTO translations (entity_type, entity_id, field_name, language_code, field_value)
SELECT DISTINCT ON (d.keep_id, t.field_name, t.language_code)
       t.entity_type, d.keep_id::text, t.field_name, t.language_code, t.field_value
FROM translations t JOIN svc_dup d ON t.entity_id = d.old_id::text
WHERE upper(t.entity_type) = 'SUPPORTEDSERVICE'
  AND t.field_value IS NOT NULL AND t.field_value <> ''
  AND NOT EXISTS (SELECT 1 FROM translations k
                  WHERE upper(k.entity_type) = 'SUPPORTEDSERVICE' AND k.entity_id = d.keep_id::text
                    AND k.field_name = t.field_name AND k.language_code = t.language_code)
ORDER BY d.keep_id, t.field_name, t.language_code, d.old_id;
DELETE FROM translations t USING svc_dup d
WHERE upper(t.entity_type) = 'SUPPORTEDSERVICE' AND t.entity_id = d.old_id::text;

-- A keeper without an icon takes the first copy's icon (the file stays in use, so it is not deleted).
UPDATE supported_services s
SET icon_url = (SELECT c.icon_url FROM svc_dup d JOIN supported_services c ON c.id = d.old_id
                WHERE d.keep_id = s.id AND c.icon_url IS NOT NULL ORDER BY c.id LIMIT 1)
WHERE s.icon_url IS NULL AND s.id IN (SELECT keep_id FROM svc_dup);

DELETE FROM supported_services s USING svc_dup d WHERE s.id = d.old_id;

-- Every remaining row is the shared one for its name.
UPDATE supported_services SET gym_id = NULL, name = trim(name) WHERE gym_id IS NOT NULL OR name <> trim(name);

CREATE UNIQUE INDEX IF NOT EXISTS ux_supported_services_shared_name
    ON supported_services (lower(trim(name))) WHERE gym_id IS NULL;
