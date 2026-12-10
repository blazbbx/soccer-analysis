-- A sportorvosi modul egyszerűsítése (docs/tervek/sportorvosi-egyszerusites.md).

-- 1. A dátumjavítás helyett elutasítás a rossz dátum miatt. A dátumjavítás oszlopai megszűnnek; a javított dátum a
--    valid_until oszlopban marad. Az oszlopokkal együtt a rájuk épülő index, idegen kulcs és CHECK kényszerek is törlődnek.
ALTER TABLE medical_certificates
    DROP COLUMN date_corrected_at,
    DROP COLUMN date_corrected_by_user_id,
    DROP COLUMN date_corrected_by_role,
    DROP COLUMN original_valid_until;
ALTER TABLE medical_certificates DROP CONSTRAINT ck_medical_certificates_rejection_reason;
ALTER TABLE medical_certificates ADD CONSTRAINT ck_medical_certificates_rejection_reason
    CHECK (rejection_reason IN ('ILLEGIBLE', 'NOT_REDACTED', 'WRONG_PERSON', 'RESULT_MISMATCH', 'WRONG_DATE', 'OTHER'));

-- 2. A platform adminnak nincs sportorvosi hozzáférése: a break-glass napló és az utoljára igénylő klubok listája,
--    amely csak ennek szólt, megszűnik. A régi MEDICAL_ naplósorokat a takarítás a megőrzési idő után törli.
DROP TABLE medical_admin_accesses;
ALTER TABLE player_profiles DROP COLUMN medical_last_required_club_ids;

-- 3. Az igazolás a játékoshoz tartozik, a sor nem tárol címzetteket. Egy klub akkor látja, ha igényli, kész, és a
--    család elfogadta a tájékoztatóját: ezt a gyerek–klub páronkénti elfogadás rögzíti.
CREATE TABLE medical_club_acceptances (
    player_profile_id uuid NOT NULL,
    club_id uuid NOT NULL,
    notice_version integer,
    accepted_at timestamp with time zone NOT NULL,
    accepted_by_user_id uuid,
    CONSTRAINT medical_club_acceptances_pkey PRIMARY KEY (player_profile_id, club_id),
    CONSTRAINT fk_medical_club_acceptances_profile FOREIGN KEY (player_profile_id) REFERENCES player_profiles(id) ON DELETE CASCADE,
    CONSTRAINT fk_medical_club_acceptances_club FOREIGN KEY (club_id) REFERENCES clubs(id) ON DELETE CASCADE,
    CONSTRAINT fk_medical_club_acceptances_user FOREIGN KEY (accepted_by_user_id) REFERENCES users(id) ON DELETE SET NULL
);
CREATE INDEX ix_medical_club_acceptances_club ON medical_club_acceptances (club_id);

-- Meglévő adatok: az a klub, amelyik az aktuális igazolást eddig látta (címzett volt), elfogadottnak számít, így a
-- láthatóság a migráció után sem változik. A tájékoztató verziója az, amelyet a beküldéskor mutattunk: a beküldés
-- naplósorában notices=<klub>:<verzió>,... áll. Ha a naplósor már nincs meg, a verzió NULL (ismeretlen), és nem a
-- klub mostani verziója, mert azt a család nem feltétlenül látta.
INSERT INTO medical_club_acceptances (player_profile_id, club_id, notice_version, accepted_at)
SELECT DISTINCT ON (c.player_profile_id, club.id) c.player_profile_id, club.id, shown.version, c.completed_at
FROM medical_certificates c
CROSS JOIN LATERAL unnest(c.club_ids) AS recipient(club_id)
JOIN clubs club ON club.id = recipient.club_id
LEFT JOIN LATERAL (
    SELECT substring(a.details FROM club.id::text || ':([0-9]+)')::integer AS version
    FROM audit_events a
    -- A target_type a (target_type, target_id) indexhez kell, enélkül igazolásonként a teljes napló végigolvasódna.
    WHERE a.target_type = 'MEDICAL_CERTIFICATE' AND a.target_id = c.id::text
      AND a.event_type = 'MEDICAL_CERTIFICATE_SUBMITTED'
    ORDER BY a.created_at DESC
    LIMIT 1
) shown ON true
WHERE c.completed_at IS NOT NULL AND c.superseded_at IS NULL AND c.withdrawn_at IS NULL;

ALTER TABLE medical_certificates DROP COLUMN club_ids;

-- 4. Az olvasatlan jelzés megszűnik.
DROP TABLE medical_parent_seen;
