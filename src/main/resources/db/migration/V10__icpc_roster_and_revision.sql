ALTER TABLE icpc_configs ADD COLUMN revision BIGINT NOT NULL DEFAULT 0;
ALTER TABLE icpc_configs ADD COLUMN run_number BIGINT NOT NULL DEFAULT 0;

UPDATE icpc_configs SET solvers_required = 1
WHERE status = 'SETUP' AND solvers_required = 2
  AND tournament_id IN (SELECT id FROM tournaments WHERE team_max_size = 1);

CREATE TABLE icpc_start_roster (
    tournament_id BIGINT NOT NULL,
    entrant_id BIGINT NOT NULL,
    display_name VARCHAR(255) NOT NULL,
    PRIMARY KEY (tournament_id, entrant_id),
    FOREIGN KEY (tournament_id) REFERENCES tournaments(id) ON DELETE CASCADE,
    FOREIGN KEY (entrant_id) REFERENCES entrants(id) ON DELETE CASCADE
);

-- Legacy withdrawals cannot erase a team with recorded attempts.
INSERT INTO icpc_start_roster (tournament_id, entrant_id, display_name)
SELECT e.tournament_id, e.id, e.display_name
FROM entrants e JOIN icpc_configs c ON c.tournament_id = e.tournament_id
WHERE c.status <> 'SETUP' AND e.kind = 'TEAM'
  AND (e.status = 'ACTIVE' OR EXISTS (
    SELECT 1 FROM icpc_attempts a WHERE a.tournament_id = e.tournament_id AND a.entrant_id = e.id
  ));
