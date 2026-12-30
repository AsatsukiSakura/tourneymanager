-- ACM-ICPC style osu! marathon format (default: 13 maps A-M, TS3 single MP room, 2 distinct solvers).
-- Compatible with MySQL 8.0.19+ and H2 MODE=MySQL.

ALTER TABLE tournaments
    DROP CONSTRAINT ck_tournaments_format;

ALTER TABLE tournaments
    ADD CONSTRAINT ck_tournaments_format
        CHECK (format IN ('SOLO_1V1', 'TEAM_PREMADE', 'TEAM_DRAFT', 'BATTLE_ROYALE', 'ICPC'));

ALTER TABLE tournaments
    DROP CONSTRAINT ck_tournaments_team_size;

ALTER TABLE tournaments
    ADD CONSTRAINT ck_tournaments_team_size CHECK (
        (team_min_size IS NULL OR (format = 'ICPC' AND team_min_size >= 1) OR (format <> 'ICPC' AND team_min_size >= 2))
        AND (team_max_size IS NULL OR (format = 'ICPC' AND team_max_size >= 1) OR (format <> 'ICPC' AND team_max_size >= 2))
        AND (team_min_size IS NULL OR team_max_size IS NULL OR team_min_size <= team_max_size)
    );

CREATE TABLE icpc_configs (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    tournament_id BIGINT NOT NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'SETUP',
    contest_start_at DATETIME,
    contest_end_at DATETIME,
    duration_minutes INT NOT NULL DEFAULT 180,
    solvers_required INT NOT NULL DEFAULT 2,
    pass_score_threshold BIGINT NOT NULL DEFAULT 500000,
    penalty_score_threshold BIGINT NOT NULL DEFAULT 400000,
    wrong_attempt_penalty_minutes INT NOT NULL DEFAULT 15,
    max_simultaneous_players INT NOT NULL DEFAULT 1,
    freeze_minutes_before_end INT NOT NULL DEFAULT 60,
    problems_published BOOLEAN NOT NULL DEFAULT FALSE,
    scoreboard_unfrozen BOOLEAN NOT NULL DEFAULT FALSE,
    notes VARCHAR(500) NOT NULL DEFAULT '',
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_icpccfg_tournament FOREIGN KEY (tournament_id) REFERENCES tournaments (id) ON DELETE CASCADE,
    CONSTRAINT uq_icpccfg_tournament UNIQUE (tournament_id),
    CONSTRAINT ck_icpccfg_status CHECK (status IN ('SETUP', 'LIVE', 'COMPLETED')),
    CONSTRAINT ck_icpccfg_window CHECK (contest_start_at IS NULL OR contest_end_at IS NULL OR contest_start_at < contest_end_at),
    CONSTRAINT ck_icpccfg_duration CHECK (duration_minutes >= 10 AND duration_minutes <= 1440),
    CONSTRAINT ck_icpccfg_solvers CHECK (solvers_required >= 1 AND solvers_required <= 16),
    CONSTRAINT ck_icpccfg_pass CHECK (pass_score_threshold >= 1 AND pass_score_threshold <= 10000000),
    CONSTRAINT ck_icpccfg_penalty CHECK (penalty_score_threshold >= 0 AND penalty_score_threshold <= pass_score_threshold),
    CONSTRAINT ck_icpccfg_wrong_pen CHECK (wrong_attempt_penalty_minutes >= 0 AND wrong_attempt_penalty_minutes <= 180),
    CONSTRAINT ck_icpccfg_max_simul CHECK (max_simultaneous_players >= 1 AND max_simultaneous_players <= 16),
    CONSTRAINT ck_icpccfg_freeze CHECK (freeze_minutes_before_end >= 0 AND freeze_minutes_before_end <= 720)
);

CREATE TABLE icpc_problems (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    tournament_id BIGINT NOT NULL,
    code VARCHAR(8) NOT NULL,
    sort_order INT NOT NULL,
    balloon_color VARCHAR(16) NOT NULL DEFAULT '',
    beatmap_id BIGINT NOT NULL,
    beatmapset_id BIGINT,
    artist VARCHAR(255) NOT NULL,
    title VARCHAR(255) NOT NULL,
    version VARCHAR(255) NOT NULL,
    mapper VARCHAR(128) NOT NULL DEFAULT '',
    star_rating DECIMAL(4, 2),
    total_length INT,
    bpm DECIMAL(6, 2),
    mod_spec VARCHAR(32) NOT NULL DEFAULT 'NM',
    map_status VARCHAR(24) NOT NULL DEFAULT '',
    notes VARCHAR(500) NOT NULL DEFAULT '',
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_icpcprob_tournament FOREIGN KEY (tournament_id) REFERENCES tournaments (id) ON DELETE CASCADE,
    CONSTRAINT uq_icpcprob_code UNIQUE (tournament_id, code),
    CONSTRAINT uq_icpcprob_order UNIQUE (tournament_id, sort_order),
    CONSTRAINT uq_icpcprob_beatmap UNIQUE (tournament_id, beatmap_id),
    CONSTRAINT ck_icpcprob_order CHECK (sort_order >= 1 AND sort_order <= 26),
    CONSTRAINT ck_icpcprob_beatmap CHECK (beatmap_id > 0)
);

CREATE INDEX idx_icpcprob_tournament ON icpc_problems (tournament_id, sort_order);

CREATE TABLE icpc_team_rooms (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    tournament_id BIGINT NOT NULL,
    entrant_id BIGINT NOT NULL,
    mp_link VARCHAR(255),
    mp_match_id BIGINT,
    last_imported_at DATETIME,
    last_import_note VARCHAR(500) NOT NULL DEFAULT '',
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_icpcroom_tournament FOREIGN KEY (tournament_id) REFERENCES tournaments (id) ON DELETE CASCADE,
    CONSTRAINT fk_icpcroom_entrant FOREIGN KEY (entrant_id) REFERENCES entrants (id) ON DELETE CASCADE,
    CONSTRAINT uq_icpcroom_entrant UNIQUE (tournament_id, entrant_id),
    CONSTRAINT uq_icpcroom_mpmatch UNIQUE (tournament_id, mp_match_id)
);

CREATE INDEX idx_icpcroom_tournament ON icpc_team_rooms (tournament_id, id);

CREATE TABLE icpc_attempts (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    tournament_id BIGINT NOT NULL,
    entrant_id BIGINT NOT NULL,
    problem_id BIGINT NOT NULL,
    player_osu_user_id BIGINT NOT NULL,
    player_username VARCHAR(64) NOT NULL,
    score BIGINT NOT NULL,
    accuracy DECIMAL(5, 2),
    max_combo INT,
    played_mods VARCHAR(32) NOT NULL DEFAULT '',
    passed_map BOOLEAN NOT NULL DEFAULT TRUE,
    attempted_at DATETIME NOT NULL,
    mp_match_id BIGINT,
    mp_game_id BIGINT,
    simultaneous_player_count INT NOT NULL DEFAULT 1,
    status VARCHAR(24) NOT NULL DEFAULT 'VALID',
    source VARCHAR(16) NOT NULL DEFAULT 'MANUAL',
    notes VARCHAR(500) NOT NULL DEFAULT '',
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_icpcatt_tournament FOREIGN KEY (tournament_id) REFERENCES tournaments (id) ON DELETE CASCADE,
    CONSTRAINT fk_icpcatt_entrant FOREIGN KEY (entrant_id) REFERENCES entrants (id) ON DELETE CASCADE,
    CONSTRAINT fk_icpcatt_problem FOREIGN KEY (problem_id) REFERENCES icpc_problems (id) ON DELETE RESTRICT,
    CONSTRAINT uq_icpcatt_mp_game_player UNIQUE (tournament_id, entrant_id, mp_game_id, player_osu_user_id),
    CONSTRAINT ck_icpcatt_score CHECK (score >= 0),
    CONSTRAINT ck_icpcatt_simul CHECK (simultaneous_player_count >= 1),
    CONSTRAINT ck_icpcatt_status CHECK (status IN ('VALID', 'VIOLATION_MULTI_PLAYER', 'OUT_OF_WINDOW', 'VOID')),
    CONSTRAINT ck_icpcatt_source CHECK (source IN ('MP_IMPORT', 'MANUAL'))
);

CREATE INDEX idx_icpcatt_tournament ON icpc_attempts (tournament_id, attempted_at, id);
CREATE INDEX idx_icpcatt_team_prob ON icpc_attempts (tournament_id, entrant_id, problem_id, attempted_at, id);
