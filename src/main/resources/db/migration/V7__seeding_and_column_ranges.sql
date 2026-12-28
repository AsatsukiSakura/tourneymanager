ALTER TABLE tournaments DROP CONSTRAINT ck_tournaments_bws_positive;
ALTER TABLE tournaments DROP CONSTRAINT ck_tournaments_bws_range;
ALTER TABLE tournaments MODIFY COLUMN min_bws DECIMAL(12, 2);
ALTER TABLE tournaments MODIFY COLUMN max_bws DECIMAL(12, 2);
ALTER TABLE tournaments ADD CONSTRAINT ck_tournaments_bws_positive CHECK ((min_bws IS NULL OR min_bws >= 0) AND (max_bws IS NULL OR max_bws >= 0));
ALTER TABLE tournaments ADD CONSTRAINT ck_tournaments_bws_range CHECK (min_bws IS NULL OR max_bws IS NULL OR min_bws <= max_bws);
ALTER TABLE registrations DROP CONSTRAINT ck_reg_bws;
ALTER TABLE registrations MODIFY COLUMN bws_score DECIMAL(12, 2) NOT NULL;
ALTER TABLE registrations ADD CONSTRAINT ck_reg_bws CHECK (bws_score >= 0);
ALTER TABLE team_members MODIFY COLUMN bws_score DECIMAL(12, 2);
ALTER TABLE bracket_matches MODIFY COLUMN notes VARCHAR(503) NOT NULL DEFAULT '';

ALTER TABLE tournaments ADD COLUMN seeding_stale BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE tournaments ADD COLUMN seeded_method VARCHAR(32);
ALTER TABLE tournaments ADD COLUMN seeded_stage_id BIGINT;
