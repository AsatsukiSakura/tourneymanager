-- Battle Royale (MP5 PUBG-style shrink-circle survival) format.
-- Compatible with MySQL 8.0.19+ and H2 MODE=MySQL.

ALTER TABLE tournaments
    DROP CONSTRAINT ck_tournaments_format;

ALTER TABLE tournaments
    ADD CONSTRAINT ck_tournaments_format
        CHECK (format IN ('SOLO_1V1', 'TEAM_PREMADE', 'TEAM_DRAFT', 'BATTLE_ROYALE'));

CREATE TABLE br_configs (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    tournament_id BIGINT NOT NULL,
    scoring_formula VARCHAR(16) NOT NULL DEFAULT 'MP5_2026',
    flow_preset VARCHAR(16) NOT NULL DEFAULT 'SUMMER_2026',
    ensure_fixed_map_per_round BOOLEAN NOT NULL DEFAULT TRUE,
    finale_fixed_map_last BOOLEAN NOT NULL DEFAULT TRUE,
    bonus_multiplier DECIMAL(5, 2) NOT NULL DEFAULT 1.50,
    ez_multiplier DECIMAL(5, 2) NOT NULL DEFAULT 1.50,
    max_pp INT NOT NULL DEFAULT 6000,
    max_star_rating DECIMAL(4, 2) NOT NULL DEFAULT 6.50,
    max_length_seconds INT NOT NULL DEFAULT 300,
    min_ar DECIMAL(4, 2) NOT NULL DEFAULT 8.00,
    max_ar DECIMAL(4, 2) NOT NULL DEFAULT 10.20,
    max_cs DECIMAL(4, 2) NOT NULL DEFAULT 7.00,
    lottery_min_round INT NOT NULL DEFAULT 3,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_brcfg_tournament FOREIGN KEY (tournament_id) REFERENCES tournaments (id) ON DELETE CASCADE,
    CONSTRAINT uq_brcfg_tournament UNIQUE (tournament_id),
    CONSTRAINT ck_brcfg_formula CHECK (scoring_formula IN ('MP5_2025', 'MP5_2026')),
    CONSTRAINT ck_brcfg_preset CHECK (flow_preset IN ('CLASSIC_2025', 'SUMMER_2026')),
    CONSTRAINT ck_brcfg_bonus CHECK (bonus_multiplier >= 1.00 AND bonus_multiplier <= 5.00),
    CONSTRAINT ck_brcfg_ez CHECK (ez_multiplier >= 1.00 AND ez_multiplier <= 5.00),
    CONSTRAINT ck_brcfg_lottery CHECK (lottery_min_round >= 1 AND lottery_min_round <= 10)
);

CREATE TABLE br_rooms (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    tournament_id BIGINT NOT NULL,
    code VARCHAR(24) NOT NULL,
    name VARCHAR(80) NOT NULL,
    pp_band_label VARCHAR(64) NOT NULL DEFAULT '',
    scheduled_at DATETIME,
    mp_link VARCHAR(255),
    status VARCHAR(16) NOT NULL DEFAULT 'SETUP',
    self_picks_locked BOOLEAN NOT NULL DEFAULT FALSE,
    fixed_maps_published BOOLEAN NOT NULL DEFAULT FALSE,
    starting_player_count INT,
    current_round INT NOT NULL DEFAULT 0,
    total_rounds INT NOT NULL DEFAULT 0,
    winner_entrant_id BIGINT,
    notes VARCHAR(500) NOT NULL DEFAULT '',
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_brroom_tournament FOREIGN KEY (tournament_id) REFERENCES tournaments (id) ON DELETE CASCADE,
    CONSTRAINT fk_brroom_winner FOREIGN KEY (winner_entrant_id) REFERENCES entrants (id) ON DELETE SET NULL,
    CONSTRAINT uq_brroom_code UNIQUE (tournament_id, code),
    CONSTRAINT ck_brroom_status CHECK (status IN ('SETUP', 'LIVE', 'COMPLETED')),
    CONSTRAINT ck_brroom_start_cnt CHECK (starting_player_count IS NULL OR (starting_player_count >= 2 AND starting_player_count <= 15))
);

CREATE INDEX idx_brroom_tournament ON br_rooms (tournament_id, id);

CREATE TABLE br_room_players (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    tournament_id BIGINT NOT NULL,
    room_id BIGINT NOT NULL,
    entrant_id BIGINT NOT NULL,
    pp_snapshot DECIMAL(8, 2),
    checked_in BOOLEAN NOT NULL DEFAULT TRUE,
    status VARCHAR(16) NOT NULL DEFAULT 'ALIVE',
    eliminated_in_round INT,
    survived_rounds INT NOT NULL DEFAULT 0,
    manual_tiebreak_order INT,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_brplayer_tournament FOREIGN KEY (tournament_id) REFERENCES tournaments (id) ON DELETE CASCADE,
    CONSTRAINT fk_brplayer_room FOREIGN KEY (room_id) REFERENCES br_rooms (id) ON DELETE CASCADE,
    CONSTRAINT fk_brplayer_entrant FOREIGN KEY (entrant_id) REFERENCES entrants (id) ON DELETE CASCADE,
    CONSTRAINT uq_brplayer_tournament_entrant UNIQUE (tournament_id, entrant_id),
    CONSTRAINT ck_brplayer_status CHECK (status IN ('ALIVE', 'ELIMINATED', 'NO_SHOW', 'WINNER'))
);

CREATE INDEX idx_brplayer_room ON br_room_players (room_id, id);

CREATE TABLE br_room_maps (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    tournament_id BIGINT NOT NULL,
    room_id BIGINT NOT NULL,
    source VARCHAR(16) NOT NULL,
    owner_entrant_id BIGINT,
    beatmap_id BIGINT NOT NULL,
    beatmapset_id BIGINT,
    artist VARCHAR(255) NOT NULL,
    title VARCHAR(255) NOT NULL,
    version VARCHAR(255) NOT NULL,
    mapper VARCHAR(128) NOT NULL DEFAULT '',
    star_rating DECIMAL(4, 2),
    total_length INT,
    bpm DECIMAL(7, 2),
    ar DECIMAL(4, 2),
    cs DECIMAL(4, 2),
    fixed_mod VARCHAR(8) NOT NULL DEFAULT 'NM',
    bonus_mod VARCHAR(16) NOT NULL DEFAULT 'NM',
    forced_mod VARCHAR(32) NOT NULL DEFAULT '',
    is_finale BOOLEAN NOT NULL DEFAULT FALSE,
    approved BOOLEAN NOT NULL DEFAULT TRUE,
    review_note VARCHAR(500) NOT NULL DEFAULT '',
    revealed BOOLEAN NOT NULL DEFAULT FALSE,
    played_in_round INT,
    played_game_index INT,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_brmap_tournament FOREIGN KEY (tournament_id) REFERENCES tournaments (id) ON DELETE CASCADE,
    CONSTRAINT fk_brmap_room FOREIGN KEY (room_id) REFERENCES br_rooms (id) ON DELETE CASCADE,
    CONSTRAINT fk_brmap_owner FOREIGN KEY (owner_entrant_id) REFERENCES entrants (id) ON DELETE SET NULL,
    CONSTRAINT ck_brmap_source CHECK (source IN ('HOST_FIXED', 'SELF_PICK')),
    CONSTRAINT ck_brmap_beatmap CHECK (beatmap_id > 0),
    CONSTRAINT ck_brmap_fixed_mod CHECK (fixed_mod IN ('NM', 'DT', 'HT'))
);

CREATE INDEX idx_brmap_room_source ON br_room_maps (room_id, source);

CREATE TABLE br_room_games (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    room_id BIGINT NOT NULL,
    round_number INT NOT NULL,
    game_index INT NOT NULL,
    round_game_index INT NOT NULL,
    map_id BIGINT NOT NULL,
    alive_count INT NOT NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'PENDING',
    mp_game_id BIGINT,
    notes VARCHAR(500) NOT NULL DEFAULT '',
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_brgame_room FOREIGN KEY (room_id) REFERENCES br_rooms (id) ON DELETE CASCADE,
    CONSTRAINT fk_brgame_map FOREIGN KEY (map_id) REFERENCES br_room_maps (id),
    CONSTRAINT uq_brgame_room_index UNIQUE (room_id, game_index),
    CONSTRAINT ck_brgame_round CHECK (round_number >= 1),
    CONSTRAINT ck_brgame_index CHECK (game_index >= 1),
    CONSTRAINT ck_brgame_rindex CHECK (round_game_index >= 1),
    CONSTRAINT ck_brgame_alive CHECK (alive_count >= 1),
    CONSTRAINT ck_brgame_status CHECK (status IN ('PENDING', 'COMPLETED', 'VOID'))
);

CREATE INDEX idx_brgame_room_round ON br_room_games (room_id, round_number, game_index);

CREATE TABLE br_game_scores (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    game_id BIGINT NOT NULL,
    entrant_id BIGINT NOT NULL,
    raw_score BIGINT NOT NULL DEFAULT 0,
    played_mods VARCHAR(32) NOT NULL DEFAULT '',
    bonus_applied BOOLEAN NOT NULL DEFAULT FALSE,
    ez_applied BOOLEAN NOT NULL DEFAULT FALSE,
    adjusted_score BIGINT NOT NULL DEFAULT 0,
    rank_position INT,
    points_awarded DECIMAL(12, 6) NOT NULL DEFAULT 0,
    z_score DECIMAL(12, 6) NOT NULL DEFAULT 0,
    disconnected BOOLEAN NOT NULL DEFAULT FALSE,
    proof_note VARCHAR(255) NOT NULL DEFAULT '',
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_brscore_game FOREIGN KEY (game_id) REFERENCES br_room_games (id) ON DELETE CASCADE,
    CONSTRAINT fk_brscore_entrant FOREIGN KEY (entrant_id) REFERENCES entrants (id) ON DELETE CASCADE,
    CONSTRAINT uq_brscore_game_entrant UNIQUE (game_id, entrant_id),
    CONSTRAINT ck_brscore_raw CHECK (raw_score >= 0),
    CONSTRAINT ck_brscore_adj CHECK (adjusted_score >= 0)
);

CREATE INDEX idx_brscore_game ON br_game_scores (game_id);
