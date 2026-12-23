-- Tourney Manager initial schema (MySQL 8 / H2 MySQL compatibility mode for tests).
-- Business timestamps are local Asia/Shanghai datetimes (no timezone offset).

CREATE TABLE users (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    osu_user_id BIGINT NOT NULL,
    username VARCHAR(64) NOT NULL,
    avatar_url VARCHAR(512),
    country_code VARCHAR(8),
    pp DECIMAL(10, 2),
    global_rank INT,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_users_osu_user_id UNIQUE (osu_user_id),
    CONSTRAINT ck_users_osu_user_id CHECK (osu_user_id > 0),
    CONSTRAINT ck_users_global_rank CHECK (global_rank IS NULL OR global_rank > 0)
);

CREATE TABLE tournaments (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    name VARCHAR(120) NOT NULL,
    ruleset VARCHAR(8) NOT NULL,
    format VARCHAR(24) NOT NULL DEFAULT 'SOLO_1V1',
    status VARCHAR(24) NOT NULL DEFAULT 'DRAFT',
    start_date DATE,
    description TEXT NOT NULL,
    registration_opens_at DATETIME,
    registration_closes_at DATETIME,
    min_rank INT,
    max_rank INT,
    min_bws DECIMAL(8, 2),
    max_bws DECIMAL(8, 2),
    team_min_size INT,
    team_max_size INT,
    seeding_method VARCHAR(24) NOT NULL DEFAULT 'Z_SCORE',
    bracket_type VARCHAR(32) NOT NULL DEFAULT 'SINGLE_ELIMINATION',
    creator_user_id BIGINT NOT NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_tournaments_creator FOREIGN KEY (creator_user_id) REFERENCES users (id),
    CONSTRAINT ck_tournaments_ruleset CHECK (ruleset IN ('OSU', 'TAIKO', 'CATCH', 'MANIA')),
    CONSTRAINT ck_tournaments_format CHECK (format IN ('SOLO_1V1', 'TEAM_PREMADE', 'TEAM_DRAFT')),
    CONSTRAINT ck_tournaments_status CHECK (status IN ('DRAFT', 'REGISTRATION', 'QUALIFIERS', 'BRACKET', 'COMPLETED', 'ARCHIVED')),
    CONSTRAINT ck_tournaments_seeding CHECK (seeding_method IN ('Z_SCORE', 'AVG_RANK', 'TOTAL_SCORE')),
    CONSTRAINT ck_tournaments_bracket CHECK (bracket_type IN ('SINGLE_ELIMINATION', 'DOUBLE_ELIMINATION')),
    CONSTRAINT ck_tournaments_rank_positive CHECK ((min_rank IS NULL OR min_rank > 0) AND (max_rank IS NULL OR max_rank > 0)),
    CONSTRAINT ck_tournaments_rank_range CHECK (min_rank IS NULL OR max_rank IS NULL OR min_rank <= max_rank),
    CONSTRAINT ck_tournaments_bws_positive CHECK ((min_bws IS NULL OR min_bws >= 0) AND (max_bws IS NULL OR max_bws >= 0)),
    CONSTRAINT ck_tournaments_bws_range CHECK (min_bws IS NULL OR max_bws IS NULL OR min_bws <= max_bws),
    CONSTRAINT ck_tournaments_team_size CHECK (
        (team_min_size IS NULL OR team_min_size >= 2)
        AND (team_max_size IS NULL OR team_max_size >= 2)
        AND (team_min_size IS NULL OR team_max_size IS NULL OR team_min_size <= team_max_size)
    )
);

CREATE INDEX idx_tournaments_status ON tournaments (status);
CREATE INDEX idx_tournaments_ruleset_format ON tournaments (ruleset, format);
CREATE INDEX idx_tournaments_creator ON tournaments (creator_user_id);

CREATE TABLE tournament_staff_roles (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    tournament_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    role_name VARCHAR(24) NOT NULL,
    assigned_by_user_id BIGINT,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_staff_tournament FOREIGN KEY (tournament_id) REFERENCES tournaments (id) ON DELETE CASCADE,
    CONSTRAINT fk_staff_user FOREIGN KEY (user_id) REFERENCES users (id),
    CONSTRAINT fk_staff_assigned_by FOREIGN KEY (assigned_by_user_id) REFERENCES users (id),
    CONSTRAINT uq_staff_tournament_user_role UNIQUE (tournament_id, user_id, role_name),
    CONSTRAINT ck_staff_role CHECK (role_name IN ('HOST', 'ADMIN', 'MAPPOOLER', 'REFEREE', 'STREAMER', 'COMMENTATOR'))
);

CREATE INDEX idx_staff_user ON tournament_staff_roles (user_id);
CREATE INDEX idx_staff_tournament ON tournament_staff_roles (tournament_id);

CREATE TABLE registrations (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    tournament_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    osu_user_id BIGINT NOT NULL,
    username VARCHAR(64) NOT NULL,
    rank_value INT NOT NULL,
    badge_count INT NOT NULL DEFAULT 0,
    bws_score DECIMAL(8, 2) NOT NULL,
    status VARCHAR(24) NOT NULL DEFAULT 'PENDING',
    player_note VARCHAR(500) NOT NULL DEFAULT '',
    review_note VARCHAR(500) NOT NULL DEFAULT '',
    reviewed_by_user_id BIGINT,
    reviewed_at DATETIME,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_reg_tournament FOREIGN KEY (tournament_id) REFERENCES tournaments (id) ON DELETE CASCADE,
    CONSTRAINT fk_reg_user FOREIGN KEY (user_id) REFERENCES users (id),
    CONSTRAINT fk_reg_reviewer FOREIGN KEY (reviewed_by_user_id) REFERENCES users (id),
    CONSTRAINT uq_reg_tournament_osu UNIQUE (tournament_id, osu_user_id),
    CONSTRAINT ck_reg_status CHECK (status IN ('PENDING', 'APPROVED', 'WAITLISTED', 'REJECTED', 'WITHDRAWN')),
    CONSTRAINT ck_reg_rank CHECK (rank_value > 0),
    CONSTRAINT ck_reg_badges CHECK (badge_count >= 0 AND badge_count <= 20),
    CONSTRAINT ck_reg_bws CHECK (bws_score >= 0)
);

CREATE INDEX idx_reg_tournament_status ON registrations (tournament_id, status);
CREATE INDEX idx_reg_user ON registrations (user_id);

CREATE TABLE teams (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    tournament_id BIGINT NOT NULL,
    name VARCHAR(80) NOT NULL,
    name_key VARCHAR(80) NOT NULL,
    tag VARCHAR(12),
    description VARCHAR(500) NOT NULL DEFAULT '',
    captain_user_id BIGINT NOT NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'DRAFT',
    review_note VARCHAR(500) NOT NULL DEFAULT '',
    reviewed_by_user_id BIGINT,
    reviewed_at DATETIME,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_team_tournament FOREIGN KEY (tournament_id) REFERENCES tournaments (id) ON DELETE CASCADE,
    CONSTRAINT fk_team_captain FOREIGN KEY (captain_user_id) REFERENCES users (id),
    CONSTRAINT fk_team_reviewer FOREIGN KEY (reviewed_by_user_id) REFERENCES users (id),
    CONSTRAINT uq_team_tournament_name_key UNIQUE (tournament_id, name_key),
    CONSTRAINT ck_team_status CHECK (status IN ('DRAFT', 'PENDING', 'APPROVED', 'WAITLISTED', 'REJECTED', 'WITHDRAWN'))
);

CREATE INDEX idx_team_tournament_status ON teams (tournament_id, status);
CREATE INDEX idx_team_captain ON teams (captain_user_id);

CREATE TABLE team_members (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    team_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    osu_user_id BIGINT NOT NULL,
    username VARCHAR(64) NOT NULL,
    rank_value INT,
    badge_count INT NOT NULL DEFAULT 0,
    bws_score DECIMAL(8, 2),
    member_role VARCHAR(12) NOT NULL DEFAULT 'MEMBER',
    status VARCHAR(12) NOT NULL DEFAULT 'ACTIVE',
    invited_by_user_id BIGINT,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_member_team FOREIGN KEY (team_id) REFERENCES teams (id) ON DELETE CASCADE,
    CONSTRAINT fk_member_user FOREIGN KEY (user_id) REFERENCES users (id),
    CONSTRAINT fk_member_invited_by FOREIGN KEY (invited_by_user_id) REFERENCES users (id),
    CONSTRAINT uq_member_team_user UNIQUE (team_id, user_id),
    CONSTRAINT ck_member_role CHECK (member_role IN ('CAPTAIN', 'MEMBER')),
    CONSTRAINT ck_member_status CHECK (status IN ('ACTIVE', 'INVITED', 'REMOVED')),
    CONSTRAINT ck_member_rank CHECK (rank_value IS NULL OR rank_value > 0),
    CONSTRAINT ck_member_badges CHECK (badge_count >= 0 AND badge_count <= 20)
);

CREATE INDEX idx_member_team_status ON team_members (team_id, status);
CREATE INDEX idx_member_user ON team_members (user_id, status);

CREATE TABLE team_join_requests (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    team_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    osu_user_id BIGINT NOT NULL,
    username VARCHAR(64) NOT NULL,
    message VARCHAR(500) NOT NULL DEFAULT '',
    status VARCHAR(16) NOT NULL DEFAULT 'PENDING',
    decided_by_user_id BIGINT,
    decided_at DATETIME,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_join_team FOREIGN KEY (team_id) REFERENCES teams (id) ON DELETE CASCADE,
    CONSTRAINT fk_join_user FOREIGN KEY (user_id) REFERENCES users (id),
    CONSTRAINT fk_join_decided_by FOREIGN KEY (decided_by_user_id) REFERENCES users (id),
    CONSTRAINT uq_join_team_user UNIQUE (team_id, user_id),
    CONSTRAINT ck_join_status CHECK (status IN ('PENDING', 'APPROVED', 'REJECTED', 'CANCELLED'))
);

CREATE INDEX idx_join_team_status ON team_join_requests (team_id, status);
CREATE INDEX idx_join_user ON team_join_requests (user_id);

CREATE TABLE entrants (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    tournament_id BIGINT NOT NULL,
    kind VARCHAR(8) NOT NULL,
    registration_id BIGINT,
    team_id BIGINT,
    osu_user_id BIGINT,
    display_name VARCHAR(80) NOT NULL,
    seed_value INT,
    status VARCHAR(16) NOT NULL DEFAULT 'ACTIVE',
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_entrant_tournament FOREIGN KEY (tournament_id) REFERENCES tournaments (id) ON DELETE CASCADE,
    CONSTRAINT fk_entrant_registration FOREIGN KEY (registration_id) REFERENCES registrations (id) ON DELETE SET NULL,
    CONSTRAINT fk_entrant_team FOREIGN KEY (team_id) REFERENCES teams (id) ON DELETE SET NULL,
    CONSTRAINT uq_entrant_tournament_registration UNIQUE (tournament_id, registration_id),
    CONSTRAINT uq_entrant_tournament_team UNIQUE (tournament_id, team_id),
    CONSTRAINT ck_entrant_kind CHECK (kind IN ('PLAYER', 'TEAM')),
    CONSTRAINT ck_entrant_status CHECK (status IN ('ACTIVE', 'WITHDRAWN', 'DISQUALIFIED')),
    CONSTRAINT ck_entrant_seed CHECK (seed_value IS NULL OR seed_value > 0)
);

CREATE INDEX idx_entrant_tournament_status ON entrants (tournament_id, status);
CREATE INDEX idx_entrant_seed ON entrants (tournament_id, seed_value);

CREATE TABLE stages (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    tournament_id BIGINT NOT NULL,
    name VARCHAR(64) NOT NULL,
    type VARCHAR(16) NOT NULL,
    sort_order INT NOT NULL DEFAULT 0,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_stage_tournament FOREIGN KEY (tournament_id) REFERENCES tournaments (id) ON DELETE CASCADE,
    CONSTRAINT uq_stage_tournament_type UNIQUE (tournament_id, type),
    CONSTRAINT ck_stage_type CHECK (type IN ('QUALIFIERS', 'RO256', 'RO128', 'RO64', 'RO32', 'RO16', 'QF', 'SF', 'FINALS', 'GF'))
);

CREATE INDEX idx_stage_tournament_order ON stages (tournament_id, sort_order);

CREATE TABLE mappools (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    stage_id BIGINT NOT NULL,
    name VARCHAR(100) NOT NULL,
    description VARCHAR(500) NOT NULL DEFAULT '',
    published BOOLEAN NOT NULL DEFAULT FALSE,
    published_at DATETIME,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_mappool_stage FOREIGN KEY (stage_id) REFERENCES stages (id) ON DELETE CASCADE,
    CONSTRAINT uq_mappool_stage UNIQUE (stage_id)
);

CREATE TABLE mappool_slots (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    mappool_id BIGINT NOT NULL,
    category VARCHAR(8) NOT NULL,
    order_index INT NOT NULL,
    label VARCHAR(16) NOT NULL,
    beatmap_id BIGINT NOT NULL,
    beatmapset_id BIGINT,
    artist VARCHAR(255) NOT NULL,
    title VARCHAR(255) NOT NULL,
    version VARCHAR(255) NOT NULL,
    mapper VARCHAR(128) NOT NULL,
    star_rating DECIMAL(4, 2),
    mode VARCHAR(8),
    total_length INT,
    bpm DECIMAL(7, 2),
    custom_note VARCHAR(500) NOT NULL DEFAULT '',
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_slot_mappool FOREIGN KEY (mappool_id) REFERENCES mappools (id) ON DELETE CASCADE,
    CONSTRAINT uq_slot_pool_category_order UNIQUE (mappool_id, category, order_index),
    CONSTRAINT uq_slot_pool_label UNIQUE (mappool_id, label),
    CONSTRAINT ck_slot_category CHECK (category IN ('NM', 'HD', 'HR', 'DT', 'FM', 'TB')),
    CONSTRAINT ck_slot_order CHECK (order_index >= 1 AND order_index <= 99),
    CONSTRAINT ck_slot_beatmap CHECK (beatmap_id > 0)
);

CREATE INDEX idx_slot_mappool ON mappool_slots (mappool_id);

CREATE TABLE qualifier_sessions (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    tournament_id BIGINT NOT NULL,
    stage_id BIGINT NOT NULL,
    name VARCHAR(80) NOT NULL,
    mp_link VARCHAR(255),
    mp_match_id BIGINT,
    status VARCHAR(16) NOT NULL DEFAULT 'SCHEDULED',
    played_at DATETIME,
    created_by_user_id BIGINT NOT NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_qsession_tournament FOREIGN KEY (tournament_id) REFERENCES tournaments (id) ON DELETE CASCADE,
    CONSTRAINT fk_qsession_stage FOREIGN KEY (stage_id) REFERENCES stages (id) ON DELETE CASCADE,
    CONSTRAINT fk_qsession_creator FOREIGN KEY (created_by_user_id) REFERENCES users (id),
    CONSTRAINT ck_qsession_status CHECK (status IN ('SCHEDULED', 'LIVE', 'COMPLETED', 'VOID')),
    CONSTRAINT ck_qsession_match CHECK (mp_match_id IS NULL OR mp_match_id > 0)
);

CREATE INDEX idx_qsession_tournament_stage ON qualifier_sessions (tournament_id, stage_id);

CREATE TABLE qualifier_scores (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    tournament_id BIGINT NOT NULL,
    stage_id BIGINT NOT NULL,
    session_id BIGINT NOT NULL,
    entrant_id BIGINT NOT NULL,
    slot_id BIGINT NOT NULL,
    score_value BIGINT NOT NULL,
    accuracy DECIMAL(7, 4),
    max_combo INT,
    mods VARCHAR(64) NOT NULL DEFAULT '',
    game_index INT,
    source VARCHAR(12) NOT NULL DEFAULT 'MANUAL',
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_qscore_tournament FOREIGN KEY (tournament_id) REFERENCES tournaments (id) ON DELETE CASCADE,
    CONSTRAINT fk_qscore_stage FOREIGN KEY (stage_id) REFERENCES stages (id) ON DELETE CASCADE,
    CONSTRAINT fk_qscore_session FOREIGN KEY (session_id) REFERENCES qualifier_sessions (id) ON DELETE CASCADE,
    CONSTRAINT fk_qscore_entrant FOREIGN KEY (entrant_id) REFERENCES entrants (id) ON DELETE CASCADE,
    CONSTRAINT fk_qscore_slot FOREIGN KEY (slot_id) REFERENCES mappool_slots (id),
    CONSTRAINT uq_qscore_session_entrant_slot UNIQUE (session_id, entrant_id, slot_id),
    CONSTRAINT ck_qscore_value CHECK (score_value >= 0 AND score_value <= 9999999999),
    CONSTRAINT ck_qscore_accuracy CHECK (accuracy IS NULL OR (accuracy >= 0 AND accuracy <= 100)),
    CONSTRAINT ck_qscore_source CHECK (source IN ('MANUAL', 'MP_IMPORT'))
);

CREATE INDEX idx_qscore_session ON qualifier_scores (session_id);
CREATE INDEX idx_qscore_tournament_entrant ON qualifier_scores (tournament_id, entrant_id);

CREATE TABLE bracket_matches (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    tournament_id BIGINT NOT NULL,
    stage_id BIGINT NOT NULL,
    section VARCHAR(24) NOT NULL,
    round_number INT NOT NULL,
    round_name VARCHAR(64) NOT NULL,
    match_number INT NOT NULL,
    best_of INT NOT NULL DEFAULT 5,
    entrant1_id BIGINT,
    entrant2_id BIGINT,
    slot1_bye BOOLEAN NOT NULL DEFAULT FALSE,
    slot2_bye BOOLEAN NOT NULL DEFAULT FALSE,
    entrant1_score INT,
    entrant2_score INT,
    winner_entrant_id BIGINT,
    status VARCHAR(16) NOT NULL DEFAULT 'SCHEDULED',
    scheduled_at DATETIME,
    started_at DATETIME,
    completed_at DATETIME,
    mp_link VARCHAR(255),
    notes VARCHAR(500) NOT NULL DEFAULT '',
    next_match_id BIGINT,
    next_match_slot TINYINT,
    loser_next_match_id BIGINT,
    loser_next_match_slot TINYINT,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_bmatch_tournament FOREIGN KEY (tournament_id) REFERENCES tournaments (id) ON DELETE CASCADE,
    CONSTRAINT fk_bmatch_stage FOREIGN KEY (stage_id) REFERENCES stages (id),
    CONSTRAINT fk_bmatch_entrant1 FOREIGN KEY (entrant1_id) REFERENCES entrants (id),
    CONSTRAINT fk_bmatch_entrant2 FOREIGN KEY (entrant2_id) REFERENCES entrants (id),
    CONSTRAINT fk_bmatch_winner FOREIGN KEY (winner_entrant_id) REFERENCES entrants (id),
    CONSTRAINT fk_bmatch_next FOREIGN KEY (next_match_id) REFERENCES bracket_matches (id) ON DELETE SET NULL,
    CONSTRAINT fk_bmatch_loser_next FOREIGN KEY (loser_next_match_id) REFERENCES bracket_matches (id) ON DELETE SET NULL,
    CONSTRAINT uq_bmatch_round_match UNIQUE (tournament_id, section, round_number, match_number),
    CONSTRAINT ck_bmatch_section CHECK (section IN ('WINNERS', 'LOSERS', 'GRAND_FINAL', 'GRAND_FINAL_RESET')),
    CONSTRAINT ck_bmatch_status CHECK (status IN ('SCHEDULED', 'LIVE', 'COMPLETED', 'FORFEIT')),
    CONSTRAINT ck_bmatch_round CHECK (round_number >= 1),
    CONSTRAINT ck_bmatch_match_number CHECK (match_number >= 1),
    CONSTRAINT ck_bmatch_best_of CHECK (best_of IN (1, 3, 5, 7, 9, 11, 13, 15)),
    CONSTRAINT ck_bmatch_next_slot CHECK ((next_match_slot IS NULL OR next_match_slot IN (1, 2)) AND (loser_next_match_slot IS NULL OR loser_next_match_slot IN (1, 2))),
    CONSTRAINT ck_bmatch_scores CHECK ((entrant1_score IS NULL OR entrant1_score >= 0) AND (entrant2_score IS NULL OR entrant2_score >= 0))
);

CREATE INDEX idx_bmatch_tournament_section ON bracket_matches (tournament_id, section, round_number, match_number);
CREATE INDEX idx_bmatch_stage ON bracket_matches (stage_id);

CREATE TABLE match_games (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    match_id BIGINT NOT NULL,
    game_index INT NOT NULL,
    slot_id BIGINT,
    beatmap_id BIGINT NOT NULL,
    beatmap_title VARCHAR(255) NOT NULL DEFAULT '',
    mods VARCHAR(64) NOT NULL DEFAULT '',
    entrant1_score BIGINT NOT NULL DEFAULT 0,
    entrant2_score BIGINT NOT NULL DEFAULT 0,
    winner_entrant_id BIGINT,
    status VARCHAR(24) NOT NULL DEFAULT 'ACTIVE',
    review_note VARCHAR(500) NOT NULL DEFAULT '',
    mp_game_id BIGINT,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_game_match FOREIGN KEY (match_id) REFERENCES bracket_matches (id) ON DELETE CASCADE,
    CONSTRAINT fk_game_slot FOREIGN KEY (slot_id) REFERENCES mappool_slots (id),
    CONSTRAINT fk_game_winner FOREIGN KEY (winner_entrant_id) REFERENCES entrants (id),
    CONSTRAINT uq_game_match_index UNIQUE (match_id, game_index),
    CONSTRAINT ck_game_index CHECK (game_index >= 1),
    CONSTRAINT ck_game_status CHECK (status IN ('ACTIVE', 'WARMUP', 'REPLAYED', 'DISCONNECT_REVIEW', 'VOID')),
    CONSTRAINT ck_game_scores CHECK (entrant1_score >= 0 AND entrant2_score >= 0)
);

CREATE INDEX idx_game_match ON match_games (match_id, game_index);

CREATE TABLE match_banpicks (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    match_id BIGINT NOT NULL,
    phase VARCHAR(8) NOT NULL,
    action_order INT NOT NULL,
    entrant_id BIGINT NOT NULL,
    slot_id BIGINT NOT NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_banpick_match FOREIGN KEY (match_id) REFERENCES bracket_matches (id) ON DELETE CASCADE,
    CONSTRAINT fk_banpick_entrant FOREIGN KEY (entrant_id) REFERENCES entrants (id),
    CONSTRAINT fk_banpick_slot FOREIGN KEY (slot_id) REFERENCES mappool_slots (id),
    CONSTRAINT uq_banpick_match_slot UNIQUE (match_id, slot_id),
    CONSTRAINT uq_banpick_match_order UNIQUE (match_id, action_order),
    CONSTRAINT ck_banpick_phase CHECK (phase IN ('BAN', 'PICK')),
    CONSTRAINT ck_banpick_order CHECK (action_order >= 1)
);

CREATE INDEX idx_banpick_match ON match_banpicks (match_id);
