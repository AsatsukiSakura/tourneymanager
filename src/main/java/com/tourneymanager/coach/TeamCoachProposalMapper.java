package com.tourneymanager.coach;

import org.apache.ibatis.annotations.*;

import java.util.List;
import java.util.Optional;

@Mapper
public interface TeamCoachProposalMapper {
    @Select("SELECT * FROM team_coach_proposals WHERE id = #{id}")
    Optional<TeamCoachProposal> findById(long id);

    @Select("SELECT * FROM team_coach_proposals WHERE team_id = #{teamId} ORDER BY id DESC")
    List<TeamCoachProposal> findByTeamId(long teamId);

    @Select("""
            SELECT * FROM team_coach_proposals
            WHERE team_id = #{teamId} AND coach_user_id = #{coachUserId} AND status = 'PENDING'
            """)
    Optional<TeamCoachProposal> findPendingByTeamAndCoach(@Param("teamId") long teamId,
                                                          @Param("coachUserId") long coachUserId);

    @Select("""
            SELECT * FROM team_coach_proposals
            WHERE tournament_id = #{tournamentId} AND coach_user_id = #{coachUserId}
            ORDER BY id DESC
            """)
    List<TeamCoachProposal> findByTournamentAndCoach(@Param("tournamentId") long tournamentId,
                                                     @Param("coachUserId") long coachUserId);

    @Select("""
            SELECT * FROM team_coach_proposals
            WHERE team_id = #{teamId} AND status = 'PENDING'
            ORDER BY id DESC
            """)
    List<TeamCoachProposal> findPendingByTeam(long teamId);

    @Select("""
            SELECT * FROM team_coach_proposals
            WHERE tournament_id = #{tournamentId} AND coach_user_id = #{coachUserId} AND status = 'PENDING'
            ORDER BY id DESC
            """)
    List<TeamCoachProposal> findPendingByCoachInTournament(@Param("tournamentId") long tournamentId,
                                                           @Param("coachUserId") long coachUserId);

    @Insert("""
            INSERT INTO team_coach_proposals (tournament_id, team_id, coach_registration_id, coach_user_id,
                coach_osu_user_id, coach_username, direction, initiated_by_user_id, message, status)
            VALUES (#{tournamentId}, #{teamId}, #{coachRegistrationId}, #{coachUserId},
                #{coachOsuUserId}, #{coachUsername}, #{direction}, #{initiatedByUserId},
                COALESCE(#{message}, ''), #{status})
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(TeamCoachProposal proposal);

    @Update("""
            UPDATE team_coach_proposals
            SET status = #{status}, decided_by_user_id = #{decidedByUserId}, decided_at = CURRENT_TIMESTAMP,
                updated_at = CURRENT_TIMESTAMP
            WHERE id = #{id}
            """)
    int decide(TeamCoachProposal proposal);

    @Update("""
            <script>
            UPDATE team_coach_proposals
            SET status = 'CANCELLED', decided_at = CURRENT_TIMESTAMP, updated_at = CURRENT_TIMESTAMP
            WHERE team_id = #{teamId} AND status = 'PENDING'
            <if test="excludeId != null">AND id &lt;&gt; #{excludeId}</if>
            </script>
            """)
    int cancelOtherPendingForTeam(@Param("teamId") long teamId, @Param("excludeId") Long excludeId);

    @Update("""
            <script>
            UPDATE team_coach_proposals
            SET status = 'CANCELLED', decided_at = CURRENT_TIMESTAMP, updated_at = CURRENT_TIMESTAMP
            WHERE tournament_id = #{tournamentId} AND coach_user_id = #{coachUserId} AND status = 'PENDING'
            <if test="excludeId != null">AND id &lt;&gt; #{excludeId}</if>
            </script>
            """)
    int cancelOtherPendingForCoach(@Param("tournamentId") long tournamentId,
                                   @Param("coachUserId") long coachUserId,
                                   @Param("excludeId") Long excludeId);
}
