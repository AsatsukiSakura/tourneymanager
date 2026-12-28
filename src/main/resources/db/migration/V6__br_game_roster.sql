CREATE TABLE br_game_roster (
    game_id BIGINT NOT NULL,
    entrant_id BIGINT NOT NULL,
    PRIMARY KEY (game_id, entrant_id),
    CONSTRAINT fk_br_roster_game FOREIGN KEY (game_id) REFERENCES br_room_games (id) ON DELETE CASCADE,
    CONSTRAINT fk_br_roster_entrant FOREIGN KEY (entrant_id) REFERENCES entrants (id)
);

-- Only the unsettled round is editable. Its survivors have not been eliminated yet.
INSERT INTO br_game_roster (game_id, entrant_id)
SELECT g.id, p.entrant_id
FROM br_room_games g
JOIN br_rooms r ON r.id = g.room_id AND r.current_round = g.round_number
JOIN br_room_players p ON p.room_id = r.id
WHERE r.status = 'LIVE' AND g.status <> 'VOID' AND p.status = 'ALIVE';
