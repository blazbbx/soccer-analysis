-- Pitch type, venue and lens correction per match, saved cameras and the lens catalog.
-- IF NOT EXISTS: development databases created before Flyway already have these.

CREATE TABLE IF NOT EXISTS lens_catalog_entries (
    id uuid PRIMARY KEY,
    slug character varying(200) NOT NULL UNIQUE,
    maker character varying(200) NOT NULL,
    model character varying(300) NOT NULL,
    camera_names character varying(1000),
    lens_model character varying(20) NOT NULL,
    coefficients_json character varying(500) NOT NULL,
    zoom double precision NOT NULL,
    source character varying(30) NOT NULL
);

-- Single row (id = 1): which catalog file was imported last.
CREATE TABLE IF NOT EXISTS lens_catalog_versions (
    id bigint PRIMARY KEY,
    lensfun_version character varying(50),
    content_hash character varying(64),
    imported_at timestamp(6) without time zone
);

-- A user's cameras go with the user.
CREATE TABLE IF NOT EXISTS cameras (
    id uuid PRIMARY KEY,
    owner_id uuid NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    display_name character varying(500) NOT NULL,
    lens_model character varying(20) NOT NULL,
    lens_coefficients_json character varying(500) NOT NULL,
    zoom double precision NOT NULL,
    catalog_entry_id uuid,
    created_at timestamp(6) without time zone NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_camera_owner ON cameras (owner_id);

-- The lens columns are a snapshot, so a deleted camera only clears camera_id.
ALTER TABLE matches ADD COLUMN IF NOT EXISTS pitch_type character varying(20);
ALTER TABLE matches ADD COLUMN IF NOT EXISTS venue_type character varying(20);
ALTER TABLE matches ADD COLUMN IF NOT EXISTS lens_model character varying(20);
ALTER TABLE matches ADD COLUMN IF NOT EXISTS lens_coefficients text;
ALTER TABLE matches ADD COLUMN IF NOT EXISTS lens_zoom double precision;
ALTER TABLE matches ADD COLUMN IF NOT EXISTS lens_camera_name character varying(500);
ALTER TABLE matches ADD COLUMN IF NOT EXISTS camera_id uuid REFERENCES cameras (id) ON DELETE SET NULL;

CREATE INDEX IF NOT EXISTS ix_matches_camera ON matches (camera_id) WHERE camera_id IS NOT NULL;
