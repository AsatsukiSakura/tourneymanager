-- Group Stage, Swiss Stage (CS Major win/loss bucket & MP5 S21 fixed rounds), and Split-Entry Double Elimination.
-- Compatible with MySQL 8.0.19+ and H2 MODE=MySQL.

ALTER TABLE tournaments
    DROP CONSTRAINT ck_tournaments_bracket;

ALTER TABLE tournaments
    ADD CONSTRAINT ck_tournaments_bracket
        CHECK (bracket_type IN ('SINGLE_ELIMINATION', 'DOUBLE_ELIMINATION', 'SPLIT_DOUBLE_ELIMINATION'));

ALTER TABLE tournaments
    ADD COLUMN prelim_format VARCHAR(24) NOT NULL DEFAULT 'NONE';

ALTER TABLE tournaments
    ADD CONSTRAINT ck_tournaments_prelim_format
        CHECK (prelim_format IN ('NONE', 'GROUP_STAGE', 'SWISS'));

ALTER TABLE tournaments
    ADD COLUMN grand_final_reset_enabled BOOLEAN NOT NULL DEFAULT TRUE;

ALTER TABLE stages
    DROP CONSTRAINT ck_stage_type;

ALTER TABLE stages
    ADD CONSTRAINT ck_stage_type
        CHECK (type IN (
            'QUALIFIERS', 'GROUP_1', 'GROUP_2', 'SWISS_1', 'SWISS_2',
            'RO256', 'RO128', 'RO64', 'RO32', 'RO16', 'QF', 'SF', 'FINALS', 'GF'
        ));

ALTER TABLE bracket_matches
    DROP CONSTRAINT ck_bmatch_section;

ALTER TABLE bracket_matches
    ADD CONSTRAINT ck_bmatch_section
        CHECK (section IN ('GROUP', 'SWISS', 'WINNERS', 'LOSERS', 'GRAND_FINAL', 'GRAND_FINAL_RESET'));

ALTER TABLE bracket_matches
    ADD COLUMN group_code VARCHAR(16);

ALTER TABLE bracket_matches
    ADD COLUMN swiss_bucket VARCHAR(16);

CREATE TABLE group_stage_configs (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    tournament_id BIGINT NOT NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'SETUP',
    group_count INT NOT NULL DEFAULT 2,
    best_of INT NOT NULL DEFAULT 9,
    win_points INT NOT NULL DEFAULT 3,
    close_win_points INT NOT NULL DEFAULT 2,
    close_loss_points INT NOT NULL DEFAULT 1,
    loss_points INT NOT NULL DEFAULT 0,
    advance_wb_per_group INT NOT NULL DEFAULT 2,
    advance_lb_per_group INT NOT NULL DEFAULT 2,
    dual_mappool_mode VARCHAR(16) NOT NULL DEFAULT 'SLOT_PARITY',
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_gconfig_tournament FOREIGN KEY (tournament_id) REFERENCES tournaments (id) ON DELETE CASCADE,
    CONSTRAINT uq_gconfig_tournament UNIQUE (tournament_id),
    CONSTRAINT ck_gconfig_status CHECK (status IN ('SETUP', 'LIVE', 'COMPLETED')),
    CONSTRAINT ck_gconfig_count CHECK (group_count >= 2 AND group_count <= 8),
    CONSTRAINT ck_gconfig_bo CHECK (best_of >= 1 AND best_of <= 15),
    CONSTRAINT ck_gconfig_pool_mode CHECK (dual_mappool_mode IN ('NONE', 'SLOT_PARITY', 'ROUND_SPLIT'))
);

CREATE TABLE group_entries (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    tournament_id BIGINT NOT NULL,
    group_code VARCHAR(16) NOT NULL,
    slot_number INT NOT NULL,
    entrant_id BIGINT NOT NULL,
    tiebreak_order INT,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_gentry_tournament FOREIGN KEY (tournament_id) REFERENCES tournaments (id) ON DELETE CASCADE,
    CONSTRAINT fk_gentry_entrant FOREIGN KEY (entrant_id) REFERENCES entrants (id) ON DELETE CASCADE,
    CONSTRAINT uq_gentry_tournament_entrant UNIQUE (tournament_id, entrant_id),
    CONSTRAINT uq_gentry_group_slot UNIQUE (tournament_id, group_code, slot_number),
    CONSTRAINT ck_gentry_slot CHECK (slot_number >= 1)
);

CREATE INDEX idx_gentry_tournament_group ON group_entries (tournament_id, group_code, slot_number);

CREATE TABLE swiss_stage_configs (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    tournament_id BIGINT NOT NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'SETUP',
    mode VARCHAR(24) NOT NULL DEFAULT 'WIN_LOSS_BUCKET',
    total_rounds INT NOT NULL DEFAULT 5,
    wins_to_advance INT NOT NULL DEFAULT 3,
    losses_to_eliminate INT NOT NULL DEFAULT 3,
    best_of INT NOT NULL DEFAULT 9,
    advance_wb_count INT NOT NULL DEFAULT 4,
    advance_lb_count INT NOT NULL DEFAULT 4,
    pool1_until_round INT NOT NULL DEFAULT 2,
    current_round INT NOT NULL DEFAULT 0,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_sconfig_tournament FOREIGN KEY (tournament_id) REFERENCES tournaments (id) ON DELETE CASCADE,
    CONSTRAINT uq_sconfig_tournament UNIQUE (tournament_id),
    CONSTRAINT ck_sconfig_status CHECK (status IN ('SETUP', 'LIVE', 'COMPLETED')),
    CONSTRAINT ck_sconfig_mode CHECK (mode IN ('WIN_LOSS_BUCKET', 'FIXED_ROUNDS')),
    CONSTRAINT ck_sconfig_rounds CHECK (total_rounds >= 1 AND total_rounds <= 15),
    CONSTRAINT ck_sconfig_bo CHECK (best_of >= 1 AND best_of <= 15)
);

CREATE TABLE swiss_entries (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    tournament_id BIGINT NOT NULL,
    entrant_id BIGINT NOT NULL,
    initial_seed INT NOT NULL,
    tiebreak_order INT,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_sentry_tournament FOREIGN KEY (tournament_id) REFERENCES tournaments (id) ON DELETE CASCADE,
    CONSTRAINT fk_sentry_entrant FOREIGN KEY (entrant_id) REFERENCES entrants (id) ON DELETE CASCADE,
    CONSTRAINT uq_sentry_tournament_entrant UNIQUE (tournament_id, entrant_id),
    CONSTRAINT ck_sentry_seed CHECK (initial_seed >= 1)
);

CREATE INDEX idx_sentry_tournament_seed ON swiss_entries (tournament_id, initial_seed);
