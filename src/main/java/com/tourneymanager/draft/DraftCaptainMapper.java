package com.tourneymanager.draft;

import org.apache.ibatis.annotations.*;

import java.util.List;
import java.util.Optional;

@Mapper
public interface DraftCaptainMapper {
    @Select("SELECT * FROM draft_captains WHERE session_id = #{sessionId} ORDER BY draft_order, id")
    List<DraftCaptain> findBySessionId(long sessionId);

    @Select("SELECT * FROM draft_captains WHERE id = #{id}")
    Optional<DraftCaptain> findById(long id);

    @Select("SELECT * FROM draft_captains WHERE session_id = #{sessionId} AND team_id = #{teamId}")
    Optional<DraftCaptain> findBySessionAndTeam(@Param("sessionId") long sessionId, @Param("teamId") long teamId);

    @Select("SELECT * FROM draft_captains WHERE session_id = #{sessionId} AND registration_id = #{registrationId}")
    Optional<DraftCaptain> findBySessionAndRegistration(@Param("sessionId") long sessionId,
                                                        @Param("registrationId") long registrationId);

    @Select("SELECT * FROM draft_captains WHERE session_id = #{sessionId} AND coach_registration_id = #{coachRegistrationId}")
    Optional<DraftCaptain> findBySessionAndCoachRegistration(@Param("sessionId") long sessionId,
                                                             @Param("coachRegistrationId") long coachRegistrationId);

    @Select("SELECT * FROM draft_captains WHERE tournament_id = #{tournamentId} AND registration_id = #{registrationId}")
    Optional<DraftCaptain> findByTournamentAndRegistration(@Param("tournamentId") long tournamentId,
                                                           @Param("registrationId") long registrationId);

    @Select("SELECT * FROM draft_captains WHERE tournament_id = #{tournamentId} AND coach_registration_id = #{coachRegistrationId}")
    Optional<DraftCaptain> findByTournamentAndCoachRegistration(@Param("tournamentId") long tournamentId,
                                                                @Param("coachRegistrationId") long coachRegistrationId);

    @Select("SELECT * FROM draft_captains WHERE tournament_id = #{tournamentId} AND user_id = #{userId}")
    Optional<DraftCaptain> findByTournamentAndUser(@Param("tournamentId") long tournamentId,
                                                   @Param("userId") long userId);

    @Select("SELECT COALESCE(MAX(draft_order), 0) FROM draft_captains WHERE session_id = #{sessionId}")
    int maxDraftOrder(long sessionId);

    @Insert("""
            INSERT INTO draft_captains (session_id, tournament_id, team_id, registration_id, coach_registration_id,
                                        user_id, osu_user_id, username, draft_order)
            VALUES (#{sessionId}, #{tournamentId}, #{teamId}, #{registrationId}, #{coachRegistrationId},
                    #{userId}, #{osuUserId}, #{username}, #{draftOrder})
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(DraftCaptain captain);

    @Update("""
            UPDATE draft_captains
            SET draft_order = #{draftOrder}, updated_at = CURRENT_TIMESTAMP
            WHERE id = #{id}
            """)
    int updateOrder(@Param("id") long id, @Param("draftOrder") int draftOrder);

    @Delete("DELETE FROM draft_captains WHERE id = #{id}")
    int deleteById(long id);
}
