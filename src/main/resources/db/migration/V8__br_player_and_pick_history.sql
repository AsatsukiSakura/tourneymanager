-- Legacy values were sometimes BWS. Preserve them separately from verified PP.
ALTER TABLE br_room_players ADD COLUMN legacy_snapshot DECIMAL(8, 2);
ALTER TABLE br_room_players MODIFY COLUMN pp_snapshot DECIMAL(10, 2);
ALTER TABLE br_room_players ADD COLUMN pp_source VARCHAR(16);
ALTER TABLE br_room_players ADD COLUMN pp_ruleset VARCHAR(16);
ALTER TABLE br_room_players ADD COLUMN pp_captured_at DATETIME;
UPDATE br_room_players SET legacy_snapshot = pp_snapshot, pp_snapshot = NULL, pp_source = 'LEGACY'
WHERE pp_snapshot IS NOT NULL;

-- Keep old game references intact. Only the newest submission remains editable.
ALTER TABLE br_room_maps ADD COLUMN archived_pick BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE br_room_maps ADD COLUMN legacy_owner_id BIGINT;
UPDATE br_room_maps SET legacy_owner_id = owner_entrant_id, owner_entrant_id = NULL
WHERE source = 'HOST_FIXED' AND owner_entrant_id IS NOT NULL;
UPDATE br_room_maps SET archived_pick = TRUE, legacy_owner_id = owner_entrant_id, owner_entrant_id = NULL
WHERE source = 'SELF_PICK' AND (owner_entrant_id IS NULL OR id NOT IN (
    SELECT newest FROM (SELECT MAX(id) AS newest FROM br_room_maps
        WHERE source = 'SELF_PICK' GROUP BY room_id, owner_entrant_id) AS latest
));
ALTER TABLE br_room_maps DROP CONSTRAINT fk_brmap_owner;
ALTER TABLE br_room_maps ADD CONSTRAINT fk_brmap_owner FOREIGN KEY (owner_entrant_id) REFERENCES entrants (id);
ALTER TABLE br_room_maps ADD CONSTRAINT ck_brmap_owner CHECK (
    (source = 'HOST_FIXED' AND owner_entrant_id IS NULL AND archived_pick = FALSE)
    OR (source = 'SELF_PICK' AND ((owner_entrant_id IS NOT NULL AND archived_pick = FALSE)
        OR (owner_entrant_id IS NULL AND archived_pick = TRUE)))
);
ALTER TABLE br_room_maps ADD CONSTRAINT uq_brmap_owner UNIQUE (room_id, owner_entrant_id);
