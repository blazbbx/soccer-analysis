-- Goal detection on the upload confirmation screen: goals_json holds the worker's detections until the user
-- confirms, then the confirmed list. IF NOT EXISTS: development databases created before Flyway have both columns.
ALTER TABLE matches ADD COLUMN IF NOT EXISTS goal_detection_status character varying(255);
ALTER TABLE matches ADD COLUMN IF NOT EXISTS goals_json text;
