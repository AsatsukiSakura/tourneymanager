package com.tourneymanager.team;

import org.apache.ibatis.annotations.*;

import java.util.List;
import java.util.Optional;

@Mapper
public interface TeamJoinRequestMapper {
    @Select("SELECT * FROM team_join_requests WHERE id = #{id}")
    Optional<TeamJoinRequest> findById(long id);

    @Select("SELECT * FROM team_join_requests WHERE team_id = #{teamId} ORDER BY id DESC")
    List<TeamJoinRequest> findByTeamId(long teamId);

    @Select("SELECT * FROM team_join_requests WHERE team_id = #{teamId} AND user_id = #{userId}")
    Optional<TeamJoinRequest> findByTeamAndUser(@Param("teamId") long teamId, @Param("userId") long userId);

    @Select("""
            SELECT r.* FROM team_join_requests r JOIN teams t ON t.id = r.team_id
            WHERE t.tournament_id = #{tournamentId} AND r.user_id = #{userId} ORDER BY r.id DESC
            """)
    List<TeamJoinRequest> findByTournamentAndUser(@Param("tournamentId") long tournamentId, @Param("userId") long userId);

    @Insert("""
            INSERT INTO team_join_requests (team_id, user_id, osu_user_id, username, message, status)
            VALUES (#{teamId}, #{userId}, #{osuUserId}, #{username}, #{message}, #{status})
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(TeamJoinRequest request);

    @Update("""
            UPDATE team_join_requests
            SET username = #{username}, message = #{message}, status = 'PENDING',
                decided_by_user_id = NULL, decided_at = NULL, updated_at = CURRENT_TIMESTAMP
            WHERE id = #{id}
            """)
    int reapply(TeamJoinRequest request);

    @Update("""
            UPDATE team_join_requests
            SET status = #{status}, decided_by_user_id = #{decidedByUserId}, decided_at = CURRENT_TIMESTAMP,
                updated_at = CURRENT_TIMESTAMP
            WHERE id = #{id}
            """)
    int review(TeamJoinRequest request);
}
