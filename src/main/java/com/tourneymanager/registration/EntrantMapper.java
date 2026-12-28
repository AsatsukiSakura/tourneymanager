package com.tourneymanager.registration;

import org.apache.ibatis.annotations.*;

import java.util.List;
import java.util.Optional;

@Mapper
public interface EntrantMapper {
    @Select("SELECT * FROM entrants WHERE id = #{id}")
    Optional<Entrant> findById(long id);

    @Select("SELECT * FROM entrants WHERE tournament_id = #{tournamentId} AND registration_id = #{registrationId}")
    Optional<Entrant> findByRegistrationId(@Param("tournamentId") long tournamentId,
                                           @Param("registrationId") long registrationId);

    @Select("SELECT * FROM entrants WHERE tournament_id = #{tournamentId} AND team_id = #{teamId}")
    Optional<Entrant> findByTeamId(@Param("tournamentId") long tournamentId, @Param("teamId") long teamId);

    @Select("""
            SELECT * FROM entrants WHERE tournament_id = #{tournamentId}
            ORDER BY CASE WHEN seed_value IS NULL THEN 1 ELSE 0 END, seed_value, id
            """)
    List<Entrant> findByTournament(long tournamentId);

    @Select("""
            SELECT * FROM entrants WHERE tournament_id = #{tournamentId} AND status = 'ACTIVE'
            ORDER BY CASE WHEN seed_value IS NULL THEN 1 ELSE 0 END, seed_value, id
            """)
    List<Entrant> findActiveByTournament(long tournamentId);

    @Select("SELECT * FROM entrants WHERE tournament_id = #{tournamentId} AND osu_user_id = #{osuUserId}")
    Optional<Entrant> findByTournamentAndOsuUserId(@Param("tournamentId") long tournamentId,
                                                   @Param("osuUserId") long osuUserId);

    @Select("SELECT COUNT(*) FROM entrants WHERE tournament_id = #{tournamentId} AND status = 'ACTIVE'")
    long countActive(long tournamentId);

    @Insert("""
            INSERT INTO entrants (tournament_id, kind, registration_id, team_id, osu_user_id, display_name, seed_value, status)
            VALUES (#{tournamentId}, #{kind}, #{registrationId}, #{teamId}, #{osuUserId}, #{displayName}, #{seedValue}, #{status})
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(Entrant entrant);

    @Update("""
            UPDATE entrants SET display_name = #{displayName}, status = #{status}, updated_at = CURRENT_TIMESTAMP
            WHERE id = #{id}
            """)
    int updateStatusAndName(@Param("id") long id, @Param("displayName") String displayName, @Param("status") String status);

    @Update("UPDATE entrants SET seed_value = #{seedValue}, updated_at = CURRENT_TIMESTAMP WHERE id = #{id}")
    int updateSeed(@Param("id") long id, @Param("seedValue") Integer seedValue);

    @Update("UPDATE entrants SET seed_value = NULL, updated_at = CURRENT_TIMESTAMP WHERE tournament_id = #{tournamentId}")
    int clearSeeds(long tournamentId);

    @Select("SELECT COUNT(*) FROM entrants WHERE tournament_id = #{id} AND seed_value IS NOT NULL")
    int countSeeded(long id);
}
