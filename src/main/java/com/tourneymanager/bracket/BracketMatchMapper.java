package com.tourneymanager.bracket;

import org.apache.ibatis.annotations.*;

import java.util.List;
import java.util.Optional;

@Mapper
public interface BracketMatchMapper {
    @Select("SELECT * FROM bracket_matches WHERE id = #{id}")
    Optional<BracketMatch> findById(long id);

    @Select("SELECT * FROM bracket_matches WHERE id = #{id} FOR UPDATE")
    Optional<BracketMatch> findByIdForUpdate(long id);

    @Select("""
            SELECT * FROM bracket_matches WHERE tournament_id = #{tournamentId}
            ORDER BY CASE section
                WHEN 'GROUP' THEN 0
                WHEN 'SWISS' THEN 1
                WHEN 'WINNERS' THEN 2
                WHEN 'LOSERS' THEN 3
                WHEN 'GRAND_FINAL' THEN 4
                ELSE 5 END,
                group_code, round_number, match_number
            """)
    List<BracketMatch> findByTournament(long tournamentId);

    @Select("SELECT * FROM bracket_matches WHERE tournament_id = #{tournamentId} AND stage_id = #{stageId} ORDER BY round_number, match_number")
    List<BracketMatch> findByTournamentAndStage(@Param("tournamentId") long tournamentId, @Param("stageId") long stageId);

    @Select("SELECT COUNT(*) FROM bracket_matches WHERE tournament_id = #{tournamentId}")
    long countByTournament(long tournamentId);

    @Select("SELECT COUNT(*) FROM bracket_matches WHERE tournament_id = #{tournamentId} AND (status IN ('LIVE','FORFEIT') OR (status = 'COMPLETED' AND slot1_bye = FALSE AND slot2_bye = FALSE))")
    long countPlayed(long tournamentId);

    @Select("SELECT COUNT(*) FROM bracket_matches WHERE tournament_id = #{tournamentId} AND status IN ('SCHEDULED','LIVE')")
    long countUnfinished(long tournamentId);

    @Select("SELECT COUNT(*) FROM bracket_matches WHERE stage_id = #{stageId}")
    long countByStage(long stageId);

    @Select("""
            SELECT * FROM bracket_matches
            WHERE tournament_id = #{tournamentId} AND section = #{section} AND round_number = #{roundNumber} AND match_number = #{matchNumber}
            """)
    Optional<BracketMatch> findOne(@Param("tournamentId") long tournamentId, @Param("section") String section,
                                   @Param("roundNumber") int roundNumber, @Param("matchNumber") int matchNumber);

    @Select("""
            SELECT COUNT(*) FROM bracket_matches
            WHERE tournament_id = #{tournamentId} AND section IN ('WINNERS', 'LOSERS', 'GRAND_FINAL', 'GRAND_FINAL_RESET')
            """)
    long countKnockoutByTournament(long tournamentId);

    @Select("""
            SELECT COUNT(*) FROM bracket_matches
            WHERE tournament_id = #{tournamentId}
              AND section IN ('WINNERS', 'LOSERS', 'GRAND_FINAL', 'GRAND_FINAL_RESET')
              AND (status IN ('LIVE','FORFEIT') OR (status = 'COMPLETED' AND slot1_bye = FALSE AND slot2_bye = FALSE))
            """)
    long countKnockoutPlayed(long tournamentId);

    @Select("SELECT COUNT(*) FROM bracket_matches WHERE tournament_id = #{tournamentId} AND section = #{section}")
    long countBySection(@Param("tournamentId") long tournamentId, @Param("section") String section);

    @Select("""
            SELECT COUNT(*) FROM bracket_matches
            WHERE tournament_id = #{tournamentId} AND section = #{section}
              AND (status IN ('LIVE','FORFEIT') OR (status = 'COMPLETED' AND slot1_bye = FALSE AND slot2_bye = FALSE))
            """)
    long countPlayedBySection(@Param("tournamentId") long tournamentId, @Param("section") String section);

    @Select("""
            SELECT * FROM bracket_matches WHERE tournament_id = #{tournamentId}
            AND section = #{section} ORDER BY group_code, round_number, match_number
            """)
    List<BracketMatch> findBySection(@Param("tournamentId") long tournamentId, @Param("section") String section);

    @Insert("""
            INSERT INTO bracket_matches (tournament_id, stage_id, section, group_code, swiss_bucket, round_number, round_name, match_number,
                best_of, entrant1_id, entrant2_id, slot1_bye, slot2_bye, entrant1_score, entrant2_score,
                winner_entrant_id, status, scheduled_at, started_at, completed_at, mp_link, notes)
            VALUES (#{tournamentId}, #{stageId}, #{section}, #{groupCode}, #{swissBucket}, #{roundNumber}, #{roundName}, #{matchNumber},
                #{bestOf}, #{entrant1Id}, #{entrant2Id}, #{slot1Bye}, #{slot2Bye}, #{entrant1Score}, #{entrant2Score},
                #{winnerEntrantId}, #{status}, #{scheduledAt}, #{startedAt}, #{completedAt}, #{mpLink}, #{notes})
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(BracketMatch match);

    @Update("""
            UPDATE bracket_matches
            SET stage_id = #{stageId}, section = #{section}, group_code = #{groupCode}, swiss_bucket = #{swissBucket},
                round_number = #{roundNumber}, round_name = #{roundName},
                match_number = #{matchNumber}, best_of = #{bestOf}, entrant1_id = #{entrant1Id}, entrant2_id = #{entrant2Id},
                slot1_bye = #{slot1Bye}, slot2_bye = #{slot2Bye}, entrant1_score = #{entrant1Score},
                entrant2_score = #{entrant2Score}, winner_entrant_id = #{winnerEntrantId}, status = #{status},
                scheduled_at = #{scheduledAt}, started_at = #{startedAt}, completed_at = #{completedAt},
                mp_link = #{mpLink}, notes = #{notes}, updated_at = CURRENT_TIMESTAMP
            WHERE id = #{id}
            """)
    int update(BracketMatch match);

    @Update("""
            UPDATE bracket_matches SET next_match_id = #{nextMatchId}, next_match_slot = #{nextSlot},
                loser_next_match_id = #{loserNextMatchId}, loser_next_match_slot = #{loserNextSlot},
                updated_at = CURRENT_TIMESTAMP
            WHERE id = #{id}
            """)
    int updateWiring(@Param("id") long id, @Param("nextMatchId") Long nextMatchId, @Param("nextSlot") Integer nextSlot,
                     @Param("loserNextMatchId") Long loserNextMatchId, @Param("loserNextSlot") Integer loserNextSlot);

    @Update("""
            UPDATE bracket_matches SET entrant1_id = #{entrantId}, slot1_bye = FALSE, updated_at = CURRENT_TIMESTAMP
            WHERE id = #{matchId} AND entrant1_id IS NULL
            """)
    int fillSlot1(@Param("matchId") long matchId, @Param("entrantId") long entrantId);

    @Update("""
            UPDATE bracket_matches SET entrant2_id = #{entrantId}, slot2_bye = FALSE, updated_at = CURRENT_TIMESTAMP
            WHERE id = #{matchId} AND entrant2_id IS NULL
            """)
    int fillSlot2(@Param("matchId") long matchId, @Param("entrantId") long entrantId);

    @Update("UPDATE bracket_matches SET next_match_id = NULL, loser_next_match_id = NULL WHERE tournament_id = #{tournamentId}")
    int clearWiring(long tournamentId);

    @Update("""
            UPDATE bracket_matches SET next_match_id = NULL, loser_next_match_id = NULL
            WHERE tournament_id = #{tournamentId} AND section IN ('WINNERS', 'LOSERS', 'GRAND_FINAL', 'GRAND_FINAL_RESET')
            """)
    int clearKnockoutWiring(long tournamentId);

    @Delete("""
            DELETE FROM bracket_matches
            WHERE tournament_id = #{tournamentId} AND section IN ('WINNERS', 'LOSERS', 'GRAND_FINAL', 'GRAND_FINAL_RESET')
            """)
    int deleteKnockoutByTournament(long tournamentId);

    @Delete("DELETE FROM bracket_matches WHERE tournament_id = #{tournamentId} AND section = #{section}")
    int deleteBySection(@Param("tournamentId") long tournamentId, @Param("section") String section);

    @Delete("DELETE FROM bracket_matches WHERE tournament_id = #{tournamentId}")
    int deleteByTournament(long tournamentId);
}
