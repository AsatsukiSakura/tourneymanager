-- Snake draft tournament support (MySQL 8 / H2 MySQL compatibility mode).

ALTER TABLE tournaments
    ADD COLUMN draft_timing VARCHAR(24);

ALTER TABLE tournaments
    ADD CONSTRAINT ck_tournaments_draft_timing
        CHECK (draft_timing IS NULL OR draft_timing IN ('BEFORE_QUALIFIERS', 'AFTER_QUALIFIERS'));

ALTER TABLE registrations
    ADD COLUMN captain_volunteer BOOLEAN NOT NULL DEFAULT FALSE;

CREATE TABLE draft_sessions (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    tournament_id BIGINT NOT NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'SETUP',
    roster_size INT NOT NULL,
    current_pick_number INT NOT NULL DEFAULT 1,
    started_at DATETIME,
    completed_at DATETIME,
    finalized_at DATETIME,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_draft_session_tournament FOREIGN KEY (tournament_id) REFERENCES tournaments (id) ON DELETE CASCADE,
    CONSTRAINT uq_draft_session_tournament UNIQUE (tournament_id),
    CONSTRAINT ck_draft_session_status CHECK (status IN ('SETUP', 'LIVE', 'COMPLETED', 'FINALIZED')),
    CONSTRAINT ck_draft_session_roster_size CHECK (roster_size >= 2 AND roster_size <= 16),
    CONSTRAINT ck_draft_session_pick_num CHECK (current_pick_number >= 1)
);

CREATE TABLE draft_captains (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    session_id BIGINT NOT NULL,
    tournament_id BIGINT NOT NULL,
    team_id BIGINT NOT NULL,
    registration_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    osu_user_id BIGINT NOT NULL,
    username VARCHAR(64) NOT NULL,
    draft_order INT NOT NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_draft_captain_session FOREIGN KEY (session_id) REFERENCES draft_sessions (id) ON DELETE CASCADE,
    CONSTRAINT fk_draft_captain_tournament FOREIGN KEY (tournament_id) REFERENCES tournaments (id) ON DELETE CASCADE,
    CONSTRAINT fk_draft_captain_team FOREIGN KEY (team_id) REFERENCES teams (id) ON DELETE CASCADE,
    CONSTRAINT fk_draft_captain_reg FOREIGN KEY (registration_id) REFERENCES registrations (id) ON DELETE CASCADE,
    CONSTRAINT fk_draft_captain_user FOREIGN KEY (user_id) REFERENCES users (id),
    CONSTRAINT uq_draft_captain_session_team UNIQUE (session_id, team_id),
    CONSTRAINT uq_draft_captain_session_reg UNIQUE (session_id, registration_id),
    CONSTRAINT uq_draft_captain_session_user UNIQUE (session_id, user_id),
    CONSTRAINT ck_draft_captain_order CHECK (draft_order >= 1)
);

CREATE INDEX idx_draft_captain_session_order ON draft_captains (session_id, draft_order);

CREATE TABLE draft_picks (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    session_id BIGINT NOT NULL,
    tournament_id BIGINT NOT NULL,
    pick_number INT NOT NULL,
    round_number INT NOT NULL,
    pick_in_round INT NOT NULL,
    team_id BIGINT NOT NULL,
    captain_user_id BIGINT NOT NULL,
    registration_id BIGINT NOT NULL,
    picked_user_id BIGINT NOT NULL,
    picked_osu_user_id BIGINT NOT NULL,
    picked_username VARCHAR(64) NOT NULL,
    picked_by_user_id BIGINT NOT NULL,
    staff_override BOOLEAN NOT NULL DEFAULT FALSE,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_draft_pick_session FOREIGN KEY (session_id) REFERENCES draft_sessions (id) ON DELETE CASCADE,
    CONSTRAINT fk_draft_pick_tournament FOREIGN KEY (tournament_id) REFERENCES tournaments (id) ON DELETE CASCADE,
    CONSTRAINT fk_draft_pick_team FOREIGN KEY (team_id) REFERENCES teams (id) ON DELETE CASCADE,
    CONSTRAINT fk_draft_pick_captain_user FOREIGN KEY (captain_user_id) REFERENCES users (id),
    CONSTRAINT fk_draft_pick_reg FOREIGN KEY (registration_id) REFERENCES registrations (id) ON DELETE CASCADE,
    CONSTRAINT fk_draft_pick_picked_user FOREIGN KEY (picked_user_id) REFERENCES users (id),
    CONSTRAINT fk_draft_pick_by_user FOREIGN KEY (picked_by_user_id) REFERENCES users (id),
    CONSTRAINT uq_draft_pick_session_number UNIQUE (session_id, pick_number),
    CONSTRAINT uq_draft_pick_session_reg UNIQUE (session_id, registration_id),
    CONSTRAINT uq_draft_pick_session_user UNIQUE (session_id, picked_user_id),
    CONSTRAINT ck_draft_pick_number CHECK (pick_number >= 1),
    CONSTRAINT ck_draft_pick_round CHECK (round_number >= 1),
    CONSTRAINT ck_draft_pick_in_round CHECK (pick_in_round >= 1)
);

CREATE INDEX idx_draft_pick_session_team ON draft_picks (session_id, team_id);
