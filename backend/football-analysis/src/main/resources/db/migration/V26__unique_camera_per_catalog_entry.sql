-- A user can add a catalog entry only once. Duplicates left by concurrent requests are removed first,
-- keeping the oldest; matches that pointed to a removed duplicate lose only their camera reference.
DELETE FROM cameras c
USING cameras d
WHERE c.owner_id = d.owner_id
  AND c.catalog_entry_id = d.catalog_entry_id
  AND (c.created_at, c.id) > (d.created_at, d.id);

CREATE UNIQUE INDEX IF NOT EXISTS ux_camera_owner_catalog_entry ON cameras (owner_id, catalog_entry_id);
