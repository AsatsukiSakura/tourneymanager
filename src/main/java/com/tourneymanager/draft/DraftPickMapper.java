package com.tourneymanager.draft;

import org.apache.ibatis.annotations.*;

import java.util.List;
import java.util.Optional;

@Mapper
public interface DraftPickMapper {
    @Select("SELECT * FROM draft_picks WHERE session_id = #{sessionId} ORDER BY pick_number")
    List<DraftPick> findBySessionId(long sessionId);

    @Select("SELECT * FROM draft_picks WHERE session_id = #{sessionId} ORDER BY pick_number DESC LIMIT 1")
    Optional<DraftPick> findLatestBySessionId(long sessionId);

    @Select("SELECT * FROM draft_picks WHERE session_id = #{sessionId} AND registration_id = #{registrationId}")
    Optional<DraftPick> findBySessionAndRegistration(@Param("sessionId") long sessionId,
                                                     @Param("registrationId") long registrationId);

    @Select("SELECT * FROM draft_picks WHERE tournament_id = #{tournamentId} AND registration_id = #{registrationId}")
    Optional<DraftPick> findByTournamentAndRegistration(@Param("tournamentId") long tournamentId,
                                                        @Param("registrationId") long registrationId);

    @Select("SELECT * FROM draft_picks WHERE tournament_id = #{tournamentId} AND picked_user_id = #{userId}")
    Optional<DraftPick> findByTournamentAndUser(@Param("tournamentId") long tournamentId,
                                                @Param("userId") long userId);

    @Select("SELECT COUNT(*) FROM draft_picks WHERE session_id = #{sessionId}")
    long countBySession(long sessionId);

    @Insert("""
            INSERT INTO draft_picks (session_id, tournament_id, pick_number, round_number, pick_in_round,
                                     team_id, captain_user_id, registration_id, picked_user_id,
                                     picked_osu_user_id, picked_username, picked_by_user_id, staff_override)
            VALUES (#{sessionId}, #{tournamentId}, #{pickNumber}, #{roundNumber}, #{pickInRound},
                    #{teamId}, #{captainUserId}, #{registrationId}, #{pickedUserId},
                    #{pickedOsuUserId}, #{pickedUsername}, #{pickedByUserId}, #{staffOverride})
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(DraftPick pick);

    @Delete("DELETE FROM draft_picks WHERE id = #{id}")
    int deleteById(long id);

    @Delete("DELETE FROM draft_picks WHERE session_id = #{sessionId}")
    int deleteBySessionId(long sessionId);
}
