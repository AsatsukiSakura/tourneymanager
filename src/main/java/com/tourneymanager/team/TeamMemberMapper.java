package com.tourneymanager.team;

import org.apache.ibatis.annotations.*;

import java.util.List;
import java.util.Optional;

@Mapper
public interface TeamMemberMapper {
    @Select("SELECT * FROM team_members WHERE id = #{id}")
    Optional<TeamMember> findById(long id);

    @Select("SELECT * FROM team_members WHERE team_id = #{teamId} ORDER BY CASE member_role WHEN 'CAPTAIN' THEN 0 ELSE 1 END, id")
    List<TeamMember> findByTeamId(long teamId);

    @Select("SELECT * FROM team_members WHERE team_id = #{teamId} AND status = 'ACTIVE' ORDER BY CASE member_role WHEN 'CAPTAIN' THEN 0 ELSE 1 END, id")
    List<TeamMember> findActiveByTeamId(long teamId);

    @Select("""
            SELECT m.* FROM team_members m JOIN teams t ON m.team_id = t.id
            WHERE t.tournament_id = #{id} AND m.status = 'ACTIVE'
            ORDER BY m.team_id, CASE m.member_role WHEN 'CAPTAIN' THEN 0 ELSE 1 END, m.id
            """)
    List<TeamMember> findActiveByTournament(long id);

    @Select("SELECT * FROM team_members WHERE team_id = #{teamId} AND user_id = #{userId}")
    Optional<TeamMember> findByTeamAndUser(@Param("teamId") long teamId, @Param("userId") long userId);

    @Select("""
            SELECT m.* FROM team_members m JOIN teams t ON t.id = m.team_id
            WHERE t.tournament_id = #{tournamentId} AND m.user_id = #{userId} AND m.status = 'ACTIVE'
              AND t.status <> 'WITHDRAWN'
            """)
    List<TeamMember> findActiveInTournament(@Param("tournamentId") long tournamentId, @Param("userId") long userId);

    @Select("""
            SELECT m.* FROM team_members m JOIN teams t ON t.id = m.team_id
            WHERE t.tournament_id = #{tournamentId} AND m.user_id = #{userId} AND m.status = 'INVITED'
            ORDER BY m.id DESC
            """)
    List<TeamMember> findInvitations(@Param("tournamentId") long tournamentId, @Param("userId") long userId);

    @Select("SELECT COUNT(*) FROM team_members WHERE team_id = #{teamId} AND status = 'ACTIVE'")
    long countActive(long teamId);

    @Insert("""
            INSERT INTO team_members (team_id, user_id, osu_user_id, username, rank_value, badge_count, bws_score,
                                      member_role, status, invited_by_user_id)
            VALUES (#{teamId}, #{userId}, #{osuUserId}, #{username}, #{rankValue}, #{badgeCount}, #{bwsScore},
                    #{memberRole}, #{status}, #{invitedByUserId})
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(TeamMember member);

    @Update("""
            UPDATE team_members
            SET username = #{username}, rank_value = #{rankValue}, badge_count = #{badgeCount}, bws_score = #{bwsScore},
                member_role = #{memberRole}, status = #{status}, invited_by_user_id = #{invitedByUserId},
                updated_at = CURRENT_TIMESTAMP
            WHERE id = #{id}
            """)
    int update(TeamMember member);

    @Delete("DELETE FROM team_members WHERE team_id = #{teamId} AND user_id = #{userId} AND member_role = 'MEMBER'")
    int deleteDraftedMember(@Param("teamId") long teamId, @Param("userId") long userId);

    @Delete("DELETE FROM team_members WHERE team_id = #{teamId} AND member_role = 'MEMBER'")
    int deleteNonCaptains(long teamId);

    @Delete("DELETE FROM team_members WHERE team_id = #{teamId} AND user_id = #{userId}")
    int deleteByTeamAndUser(@Param("teamId") long teamId, @Param("userId") long userId);

    @Delete("DELETE FROM team_members WHERE team_id = #{teamId}")
    int deleteAllByTeamId(long teamId);

    @Update("""
            UPDATE team_members
            SET member_role = #{role}, updated_at = CURRENT_TIMESTAMP
            WHERE team_id = #{teamId} AND user_id = #{userId} AND status = 'ACTIVE'
            """)
    int updateMemberRole(@Param("teamId") long teamId, @Param("userId") long userId, @Param("role") String role);
}
