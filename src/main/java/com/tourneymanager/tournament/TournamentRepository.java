package com.tourneymanager.tournament;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

@Repository
public class TournamentRepository {
    private static final String SELECT_TOURNAMENT = """
            SELECT t.*, (SELECT COUNT(*) FROM participants p WHERE p.tournament_id = t.id) AS participant_count
            FROM tournaments t
            """;
    private static final RowMapper<Tournament> TOURNAMENT_MAPPER = (rs, row) -> new Tournament(
            rs.getLong("id"), rs.getString("name"), Ruleset.valueOf(rs.getString("ruleset")),
            rs.getObject("start_date", LocalDate.class), rs.getString("description"), rs.getLong("participant_count"));
    private static final RowMapper<Participant> PARTICIPANT_MAPPER = (rs, row) -> new Participant(
            rs.getLong("id"), rs.getLong("osu_user_id"), rs.getString("username"));

    private final JdbcTemplate jdbc;

    public TournamentRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public List<Tournament> findAll() {
        return jdbc.query(SELECT_TOURNAMENT + " ORDER BY t.id DESC", TOURNAMENT_MAPPER);
    }

    public Optional<Tournament> findById(long id) {
        return jdbc.query(SELECT_TOURNAMENT + " WHERE t.id = ?", TOURNAMENT_MAPPER, id).stream().findFirst();
    }

    public long create(String name, Ruleset ruleset, LocalDate startDate, String description) {
        var keys = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            var statement = connection.prepareStatement(
                    "INSERT INTO tournaments (name, ruleset, start_date, description) VALUES (?, ?, ?, ?)",
                    new String[]{"id"});
            statement.setString(1, name);
            statement.setString(2, ruleset.name());
            statement.setObject(3, startDate);
            statement.setString(4, description);
            return statement;
        }, keys);
        return Objects.requireNonNull(keys.getKey()).longValue();
    }

    public List<Participant> findParticipants(long tournamentId) {
        return jdbc.query("SELECT id, osu_user_id, username FROM participants WHERE tournament_id = ? ORDER BY id",
                PARTICIPANT_MAPPER, tournamentId);
    }

    public Participant addParticipant(long tournamentId, long osuUserId, String username) {
        var keys = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            var statement = connection.prepareStatement(
                    "INSERT INTO participants (tournament_id, osu_user_id, username) VALUES (?, ?, ?)",
                    new String[]{"id"});
            statement.setLong(1, tournamentId);
            statement.setLong(2, osuUserId);
            statement.setString(3, username);
            return statement;
        }, keys);
        return new Participant(Objects.requireNonNull(keys.getKey()).longValue(), osuUserId, username);
    }

    public boolean removeParticipant(long tournamentId, long participantId) {
        return jdbc.update("DELETE FROM participants WHERE tournament_id = ? AND id = ?",
                tournamentId, participantId) == 1;
    }
}
