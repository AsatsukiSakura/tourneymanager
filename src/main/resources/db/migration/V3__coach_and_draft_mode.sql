-- Coach role, coach registration channel, premade team coach matching, and dual draft modes (CAPTAIN / COACH).
-- Compatible with MySQL 8 and H2 MODE=MySQL.

ALTER TABLE tournaments
    ADD COLUMN draft_mode VARCHAR(16);

ALTER TABLE tournaments
    ADD CONSTRAINT ck_tournaments_draft_mode
        CHECK (draft_mode IS NULL OR draft_mode IN ('CAPTAIN', 'COACH'));

ALTER TABLE tournaments
    ADD COLUMN coach_enabled BOOLEAN NOT NULL DEFAULT FALSE;

UPDATE tournaments
SET draft_mode = 'CAPTAIN'
WHERE format = 'TEAM_DRAFT' AND draft_mode IS NULL;

CREATE TABLE coach_registrations (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    tournament_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    osu_user_id BIGINT NOT NULL,
    username VARCHAR(64) NOT NULL,
    rank_value INT,
    coach_note VARCHAR(500) NOT NULL DEFAULT '',
    status VARCHAR(24) NOT NULL DEFAULT 'PENDING',
    review_note VARCHAR(500) NOT NULL DEFAULT '',
    reviewed_by_user_id BIGINT,
    reviewed_at DATETIME,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_coach_reg_tournament FOREIGN KEY (tournament_id) REFERENCES tournaments (id) ON DELETE CASCADE,
    CONSTRAINT fk_coach_reg_user FOREIGN KEY (user_id) REFERENCES users (id),
    CONSTRAINT fk_coach_reg_reviewer FOREIGN KEY (reviewed_by_user_id) REFERENCES users (id),
    CONSTRAINT uq_coach_reg_tournament_user UNIQUE (tournament_id, user_id),
    CONSTRAINT uq_coach_reg_tournament_osu UNIQUE (tournament_id, osu_user_id),
    CONSTRAINT ck_coach_reg_status CHECK (status IN ('PENDING', 'APPROVED', 'WAITLISTED', 'REJECTED', 'WITHDRAWN')),
    CONSTRAINT ck_coach_reg_rank CHECK (rank_value IS NULL OR rank_value > 0)
);

CREATE INDEX idx_coach_reg_tournament_status ON coach_registrations (tournament_id, status);
CREATE INDEX idx_coach_reg_user ON coach_registrations (user_id);

ALTER TABLE teams
    ADD COLUMN coach_user_id BIGINT;

ALTER TABLE teams
    ADD COLUMN coach_registration_id BIGINT;

ALTER TABLE teams
    ADD CONSTRAINT fk_team_coach_user FOREIGN KEY (coach_user_id) REFERENCES users (id);

ALTER TABLE teams
    ADD CONSTRAINT fk_team_coach_reg FOREIGN KEY (coach_registration_id) REFERENCES coach_registrations (id) ON DELETE SET NULL;

CREATE INDEX idx_team_coach_user ON teams (tournament_id, coach_user_id);

CREATE TABLE team_coach_proposals (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    tournament_id BIGINT NOT NULL,
    team_id BIGINT NOT NULL,
    coach_registration_id BIGINT NOT NULL,
    coach_user_id BIGINT NOT NULL,
    coach_osu_user_id BIGINT NOT NULL,
    coach_username VARCHAR(64) NOT NULL,
    direction VARCHAR(16) NOT NULL,
    initiated_by_user_id BIGINT NOT NULL,
    message VARCHAR(500) NOT NULL DEFAULT '',
    status VARCHAR(16) NOT NULL DEFAULT 'PENDING',
    decided_by_user_id BIGINT,
    decided_at DATETIME,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_coach_prop_tournament FOREIGN KEY (tournament_id) REFERENCES tournaments (id) ON DELETE CASCADE,
    CONSTRAINT fk_coach_prop_team FOREIGN KEY (team_id) REFERENCES teams (id) ON DELETE CASCADE,
    CONSTRAINT fk_coach_prop_reg FOREIGN KEY (coach_registration_id) REFERENCES coach_registrations (id) ON DELETE CASCADE,
    CONSTRAINT fk_coach_prop_coach_user FOREIGN KEY (coach_user_id) REFERENCES users (id),
    CONSTRAINT fk_coach_prop_init_user FOREIGN KEY (initiated_by_user_id) REFERENCES users (id),
    CONSTRAINT fk_coach_prop_decided_user FOREIGN KEY (decided_by_user_id) REFERENCES users (id),
    CONSTRAINT ck_coach_prop_dir CHECK (direction IN ('TEAM_INVITE', 'COACH_APPLY')),
    CONSTRAINT ck_coach_prop_status CHECK (status IN ('PENDING', 'APPROVED', 'REJECTED', 'CANCELLED'))
);

CREATE INDEX idx_coach_prop_team_status ON team_coach_proposals (team_id, status);
CREATE INDEX idx_coach_prop_coach_status ON team_coach_proposals (tournament_id, coach_user_id, status);

ALTER TABLE draft_captains
    MODIFY COLUMN registration_id BIGINT NULL;

ALTER TABLE draft_captains
    ADD COLUMN coach_registration_id BIGINT;

ALTER TABLE draft_captains
    ADD CONSTRAINT fk_draft_captain_coach_reg FOREIGN KEY (coach_registration_id) REFERENCES coach_registrations (id) ON DELETE CASCADE;

ALTER TABLE draft_captains
    ADD CONSTRAINT uq_draft_captain_session_coach UNIQUE (session_id, coach_registration_id);

ALTER TABLE draft_captains
    ADD CONSTRAINT ck_draft_captain_source CHECK (registration_id IS NOT NULL OR coach_registration_id IS NOT NULL);
